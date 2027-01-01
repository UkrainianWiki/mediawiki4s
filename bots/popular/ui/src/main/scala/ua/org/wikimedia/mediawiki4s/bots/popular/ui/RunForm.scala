package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.{InvalidPathException, Path}
import java.time.{LocalDate, Month, Year}
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.CardSvg
import ua.org.wikimedia.mediawiki4s.pageviews.Dumps

/** The Run step's form: its fields read into the engine's [[Options]], checked by the same rules as
  * the command line's ([[Options.problems]]), each refusal named by the page's labels.
  */
object RunForm:

  /** A refusal and the setting it is shown at. */
  type Refusal = (Field, String)

  /** The period's field value of two dates; any other is a year. */
  val Dates: String = "dates"

  /** The selection's field value of every article above a number of views; any other is a top. */
  val MinViews: String = "min-views"

  /** The projects that have wikis by language, each one's part of the address and its name. */
  val Projects: Vector[(String, String)] = Vector(
    "wikipedia" -> "Wikipedia",
    "wiktionary" -> "Wiktionary",
    "wikisource" -> "Wikisource",
    "wikiquote" -> "Wikiquote",
    "wikibooks" -> "Wikibooks",
    "wikivoyage" -> "Wikivoyage",
    "wikiversity" -> "Wikiversity"
  )

  private val FourDigits = 1000 to 9999

  /** The cards' folder is chosen at Write: the count writes nothing, and the rules about the folder
    * are read at Write with it.
    */
  private val NoFolder = Path.of("")

  /** The review table's path while its field is refused: only the rules about other settings are
    * read with it.
    */
  private val StandInReview = Path.of("review.tsv")

  /** The views' least while its field is refused. */
  private val StandInViews = 1L

  /** A setting's label on the page. */
  def label(field: Field): String = field match
    case Field.Wiki         => "Wiki"
    case Field.From         => "From"
    case Field.To           => "To"
    case Field.Top          => "Top"
    case Field.MinViews     => "Minimum views"
    case Field.Spare        => "Extra articles"
    case Field.FlagBelow    => "Flag mobile below"
    case Field.FlagAbove    => "Flag mobile above"
    case Field.Connections  => "Connections"
    case Field.CardRows     => "Card rows"
    case Field.BarWidth     => "Bar width"
    case Field.ReviewIn     => "Review table"
    case Field.ReviewOut    => "Save a copy of the review table to"
    case Field.Out          => "List file"
    case Field.Cards        => "Cards folder"
    case Field.PublishList  => "List page"
    case Field.PublishCards => "Publish cards"
    case Field.CardPrefix   => "Card file prefix"
    case Field.CardLicence  => "Card licence"
    case Field.CardCategory => "Card categories, with | between them"

  /** The values a new form starts with: last year, the command line's defaults, no review path. */
  def defaults(today: LocalDate): Vector[(String, String)] =
    Vector(
      "language" -> "",
      "project" -> "wikipedia",
      "period" -> "year",
      "year" -> (today.getYear - 1).toString,
      "from" -> "",
      "to" -> "",
      "selection" -> "top",
      "top" -> Options.DefaultTop.toString,
      "spare" -> Options.DefaultSpare.toString,
      "min-views" -> "",
      "connections" -> Dumps.SiteConnections.toString,
      "review" -> ""
    )

  /** The form field a refusal of `field` is shown at: the year's for the period when `fields` ask
    * for a year, the review table's for the rule that the files are apart.
    */
  def fieldName(field: Field, fields: Vector[(String, String)]): String =
    val dates = value(fields, "period") == Dates
    field match
      case Field.Wiki        => "language"
      case Field.From        => if dates then "from" else "year"
      case Field.To          => if dates then "to" else "year"
      case Field.Top         => "top"
      case Field.MinViews    => "min-views"
      case Field.Spare       => "spare"
      case Field.FlagBelow   => "flag-below"
      case Field.FlagAbove   => "flag-above"
      case Field.Connections => "connections"
      case Field.CardRows    => "card-rows"
      case Field.BarWidth    => "bar-width"
      case Field.ReviewIn | Field.ReviewOut | Field.Out | Field.Cards | Field.PublishList |
          Field.PublishCards | Field.CardPrefix | Field.CardLicence | Field.CardCategory =>
        "review"

  /** The first value of the field `name`, `""` when the form lacks it. */
  def value(fields: Vector[(String, String)], name: String): String =
    fields.collectFirst { case (`name`, found) => found }.getOrElse("")

  /** The `Options` of the form's fields with the review table's path, or the refusals by field
    * (unknown field names ignored). A blank number takes the command line's default; with
    * `min-views` the spare articles are none and the spare field is not read. The refusals are
    * given at once: what does not parse, then the rules' refusals, read with a stand-in for each
    * value that does not parse (its default, or a placeholder path) and leaving out every rule
    * about a setting already refused and every rule about the cards' folder, which Write chooses.
    */
  def options(
      fields: Vector[(String, String)],
      today: LocalDate,
      cache: Path
  ): Either[Vector[Refusal], (Options, Path)] =
    def text(name: String): String = value(fields, name).trim
    val lastYear = Year.of(today.getYear - 1)
    val wiki = wikiOf(text("language"), text("project"))
    val period = periodOf(fields, lastYear, today)
    val atLeast = text("selection") == MinViews
    val top = whole(text("top"), Field.Top, Some(Options.DefaultTop))
    val spare = whole(text("spare"), Field.Spare, Some(Options.DefaultSpare))
    val minViews = long(text("min-views"), Field.MinViews)
    val connections = whole(text("connections"), Field.Connections, Some(Dumps.SiteConnections))
    val review = reviewPath(text("review"), wiki)
    val selection =
      if atLeast then refusalsOf(minViews) else refusalsOf(top) ++ refusalsOf(spare)
    val read = refusalsOf(wiki) ++ refusalsOf(period.refused) ++ selection ++
      refusalsOf(connections) ++ refusalsOf(review)
    val articles =
      if atLeast then Selection.AtLeast(minViews.getOrElse(StandInViews))
      else Selection.Top(top.getOrElse(Options.DefaultTop))
    val spared = if atLeast then 0 else spare.getOrElse(Options.DefaultSpare)
    val path = review.getOrElse(StandInReview)
    val taken = Options(
      wiki.getOrElse(""),
      period.from,
      period.to,
      articles,
      spared,
      allTraffic = fields.exists((name, _) => name == "all-traffic"),
      review = Some(path),
      reviewOut = None,
      MobileFlag.Default,
      Format.Text,
      out = None,
      cache,
      connections.getOrElse(Dumps.SiteConnections),
      Some(CardOptions(NoFolder, None, rowsWithin(CardSvg.DefaultRows, articles))),
      publish = None
    )
    val refused = read.map((field, _) => field).toSet
    val problems = Options
      .problems(taken, today)
      .filterNot(_.fields.exists(refused.contains))
      // The folder is a stand-in: a card's file would be in the working directory.
      .filterNot(_.fields.contains(Field.Cards))
      .map(problem => problem.fields.headOption.getOrElse(Field.Wiki) -> problem.text(label))
    val refusals = read ++ problems
    if refusals.isEmpty then Right(taken -> path) else Left(refusals)

  /** `rows` of a card, no more than a list of `selection` has and at least one. */
  private[ui] def rowsWithin(rows: Int, selection: Selection): Int = selection match
    case Selection.Top(count) => rows.min(count).max(1)
    case _                    => rows

  /** The fields of the Cards step's settings as `options` have them. */
  def cardFields(options: Options): Vector[(String, String)] =
    Vector(
      "card-rows" -> options.cards.fold("")(_.rows.toString),
      "bar-width" -> options.cards.flatMap(_.barWidth).fold("")(_.toString)
    )

  /** The fields of the Review step's mobile limits as `options` have them. */
  def flagFields(options: Options): Vector[(String, String)] =
    Vector(
      "flag-below" -> options.flag.below.toString,
      "flag-above" -> options.flag.above.toString
    )

  /** `options` with the Cards step's settings of the form, or the refusals by field. */
  def withCards(
      fields: Vector[(String, String)]
  )(options: Options): Either[Vector[Refusal], Options] =
    val usual = rowsWithin(CardSvg.DefaultRows, options.selection)
    val rows = whole(value(fields, "card-rows").trim, Field.CardRows, Some(usual))
    val barWidth = optionalWhole(value(fields, "bar-width").trim, Field.BarWidth)
    val cards = options.cards.map(
      _.copy(rows = rows.getOrElse(usual), barWidth = barWidth.getOrElse(None))
    )
    adjusted(options.copy(cards = cards), refusalsOf(rows) ++ refusalsOf(barWidth), CardFields)

  /** `options` with the Review step's mobile limits of the form, or the refusals by field. */
  def withFlags(
      fields: Vector[(String, String)]
  )(options: Options): Either[Vector[Refusal], Options] =
    val usual = MobileFlag.Default
    val below = whole(value(fields, "flag-below").trim, Field.FlagBelow, Some(usual.below))
    val above = whole(value(fields, "flag-above").trim, Field.FlagAbove, Some(usual.above))
    val flag = MobileFlag(below.getOrElse(usual.below), above.getOrElse(usual.above))
    adjusted(options.copy(flag = flag), refusalsOf(below) ++ refusalsOf(above), FlagFields)

  private val CardFields = Set(Field.CardRows, Field.BarWidth)
  private val FlagFields = Set(Field.FlagBelow, Field.FlagAbove)

  /** `options` when nothing was `refused` and no rule about `about` is broken. */
  private def adjusted(
      options: Options,
      refused: Vector[Refusal],
      about: Set[Field]
  ): Either[Vector[Refusal], Options] =
    def broken = Options
      .problems(options, LocalDate.MAX)
      .flatMap(problem => problem.fields.find(about.contains).map(_ -> problem.text(label)))
    val refusals = if refused.isEmpty then broken else refused
    if refusals.isEmpty then Right(options) else Left(refusals)

  private def refusalsOf[A](read: Either[Vector[Refusal], A]): Vector[Refusal] =
    read.left.getOrElse(Vector.empty)

  /** The wiki of a language's code and a project. A wiki's name or address, as a browser shows it,
    * may stand in the language's place and then gives both.
    */
  private def wikiOf(language: String, project: String): Either[Vector[Refusal], String] =
    val name = language
      .toLowerCase(Locale.ROOT)
      .replaceFirst("^https?://", "")
      .takeWhile(!"/?#".contains(_))
      .stripSuffix(".org")
      .replace(".m.", ".")
    if name.isEmpty then Left(Vector(Field.Wiki -> "choose the wiki's language"))
    else Right(if name.contains('.') then name else s"$name.$project")

  /** The review table's path as typed, trimmed, or why it is none; for an empty field the file of
    * `wiki` in the folder the bot runs in, so that each wiki has a table of its own.
    */
  private def reviewPath(
      typed: String,
      wiki: Either[Vector[Refusal], String]
  ): Either[Vector[Refusal], Path] =
    if typed.isBlank then
      // A wiki that no path can hold is refused by its own rule.
      val named = wiki.toOption.flatMap(name => Try(Path.of(s"review-$name.tsv")).toOption)
      Right(named.fold(StandInReview)(_.toAbsolutePath))
    else
      try Right(Path.of(typed))
      catch case _: InvalidPathException => Left(Vector(Field.ReviewIn -> s"$typed is not a path"))

  /** The period's days, a stand-in for each that does not parse, and the refusals of those. */
  private final case class Period(
      from: LocalDate,
      to: LocalDate,
      refused: Either[Vector[Refusal], Unit]
  )

  /** The period the fields ask for, last year's first or last day standing in for a day that does
    * not parse. The current year ends yesterday, the last day whose views are counted; on its first
    * day it has none, and the whole year is left for the rules to refuse.
    */
  private def periodOf(
      fields: Vector[(String, String)],
      lastYear: Year,
      today: LocalDate
  ): Period =
    def text(name: String): String = value(fields, name).trim
    val first = lastYear.atDay(1)
    val last = lastYear.atMonth(Month.DECEMBER).atEndOfMonth
    if text("period") == Dates then
      val from = date(text("from"), Field.From)
      val to = date(text("to"), Field.To)
      val refusals = Vector(from, to).flatMap(_.left.toSeq)
      Period(from.getOrElse(first), to.getOrElse(last), Either.cond(refusals.isEmpty, (), refusals))
    else
      text("year").toIntOption.filter(FourDigits.contains) match
        case Some(number) =>
          val year = Year.of(number)
          val yesterday = today.minusDays(1)
          val end = year.atMonth(Month.DECEMBER).atEndOfMonth
          val last = if yesterday.getYear == number then yesterday else end
          Period(year.atDay(1), last, Right(()))
        case None =>
          Period(first, last, Left(Vector(Field.From -> "Year is a year of four digits")))

  private def date(text: String, field: Field): Either[Refusal, LocalDate] =
    Try(LocalDate.parse(text)).toOption.toRight(field -> s"${label(field)} is a date, yyyy-mm-dd")

  private def whole(
      text: String,
      field: Field,
      default: Option[Int]
  ): Either[Vector[Refusal], Int] =
    if text.isEmpty then default.toRight(Vector(notWhole(field)))
    else text.toIntOption.toRight(Vector(notWhole(field)))

  private def long(text: String, field: Field): Either[Vector[Refusal], Long] =
    text.toLongOption.toRight(Vector(notWhole(field)))

  private def optionalWhole(text: String, field: Field): Either[Vector[Refusal], Option[Int]] =
    if text.isEmpty then Right(None)
    else text.toIntOption.map(Some(_)).toRight(Vector(notWhole(field)))

  private def notWhole(field: Field): Refusal = field -> s"${label(field)} is a whole number"
