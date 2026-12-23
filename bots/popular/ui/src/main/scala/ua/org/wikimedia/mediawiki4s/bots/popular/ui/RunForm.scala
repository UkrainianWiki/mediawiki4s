package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.{LocalDate, Month, Year}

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

  private val FourDigits = 1000 to 9999

  /** The cards' folder is chosen at Write: the count writes nothing. */
  private val NoFolder = Path.of("")

  /** A setting's label on the page. */
  def label(field: Field): String = field match
    case Field.Wiki        => "Wiki"
    case Field.From        => "From"
    case Field.To          => "To"
    case Field.Top         => "Top"
    case Field.MinViews    => "Min views"
    case Field.Spare       => "Spare"
    case Field.FlagBelow   => "Flag mobile below"
    case Field.FlagAbove   => "Flag mobile above"
    case Field.Connections => "Connections"
    case Field.CardRows    => "Card rows"
    case Field.BarWidth    => "Bar width"
    case Field.ReviewIn    => "Review table"
    case Field.ReviewOut   => "Review table to write"
    case Field.Out         => "List file"
    case Field.Cards       => "Cards folder"

  /** The values a new form starts with: last year, the command line's defaults, no review path. */
  def defaults(today: LocalDate): Vector[(String, String)] =
    Vector(
      "wiki" -> "",
      "period" -> "year",
      "year" -> (today.getYear - 1).toString,
      "from" -> "",
      "to" -> "",
      "selection" -> "top",
      "top" -> Options.DefaultTop.toString,
      "spare" -> Options.DefaultSpare.toString,
      "min-views" -> "",
      "card-rows" -> CardSvg.DefaultRows.toString,
      "bar-width" -> "",
      "flag-below" -> MobileFlag.Default.below.toString,
      "flag-above" -> MobileFlag.Default.above.toString,
      "connections" -> Dumps.SiteConnections.toString,
      "review" -> ""
    )

  /** The form field a refusal of `field` is shown at: the year's for the period when `fields` ask
    * for a year, the review table's for the rule that the files are apart.
    */
  def fieldName(field: Field, fields: Vector[(String, String)]): String =
    val dates = value(fields, "period") == Dates
    field match
      case Field.Wiki        => "wiki"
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
      case Field.ReviewIn | Field.ReviewOut | Field.Out | Field.Cards => "review"

  /** The first value of the field `name`, `""` when the form lacks it. */
  def value(fields: Vector[(String, String)], name: String): String =
    fields.collectFirst { case (`name`, found) => found }.getOrElse("")

  /** The `Options` of the form's fields with the review table's path, or the refusals by field
    * (unknown field names ignored). A blank number takes the command line's default; with
    * `min-views` the spare articles are none and the spare field is not read.
    */
  def options(
      fields: Vector[(String, String)],
      today: LocalDate,
      cache: Path
  ): Either[Vector[Refusal], (Options, Path)] =
    def text(name: String): String = value(fields, name).trim
    val wiki = text("wiki")
    val period = periodOf(fields)
    val selection =
      if text("selection") == MinViews then
        long(text("min-views"), Field.MinViews).map(views => (Selection.AtLeast(views), 0))
      else
        for
          top <- whole(text("top"), Field.Top, Some(Options.DefaultTop))
          spare <- whole(text("spare"), Field.Spare, Some(Options.DefaultSpare))
        yield (Selection.Top(top), spare)
    val below = whole(text("flag-below"), Field.FlagBelow, Some(MobileFlag.Default.below))
    val above = whole(text("flag-above"), Field.FlagAbove, Some(MobileFlag.Default.above))
    val connections = whole(text("connections"), Field.Connections, Some(Dumps.SiteConnections))
    val cardRows = whole(text("card-rows"), Field.CardRows, Some(CardSvg.DefaultRows))
    val barWidth = optionalWhole(text("bar-width"), Field.BarWidth)
    val typed = value(fields, "review")
    val review =
      if typed.isBlank then Left(Vector(Field.ReviewIn -> "give the review table's path"))
      else Right(Path.of(typed))
    val read =
      Vector(period, selection, below, above, connections, cardRows, barWidth, review)
        .flatMap(_.left.toSeq.flatten)
    val built =
      for
        dates <- period
        chosen <- selection
        flagBelow <- below
        flagAbove <- above
        connected <- connections
        rows <- cardRows
        width <- barWidth
        path <- review
      yield (dates, chosen) match
        case ((from, to), (articles, spare)) =>
          Options(
            wiki,
            from,
            to,
            articles,
            spare,
            allTraffic = fields.exists((name, _) => name == "all-traffic"),
            review = Some(path),
            reviewOut = None,
            MobileFlag(flagBelow, flagAbove),
            Format.Text,
            out = None,
            cache,
            connected,
            Some(CardOptions(NoFolder, width, rows))
          ) -> path
    built.left.map(_ => read).flatMap { taken =>
      val problems = Options.problems(taken.head, today).map { problem =>
        problem.fields.headOption.getOrElse(Field.Wiki) -> problem.text(label)
      }
      if problems.isEmpty then Right(taken) else Left(problems)
    }

  private def periodOf(
      fields: Vector[(String, String)]
  ): Either[Vector[Refusal], (LocalDate, LocalDate)] =
    def text(name: String): String = value(fields, name).trim
    if text("period") == Dates then
      val from = date(text("from"), Field.From)
      val to = date(text("to"), Field.To)
      (from, to) match
        case (Right(first), Right(last)) => Right((first, last))
        case _                           => Left(Vector(from, to).flatMap(_.left.toSeq))
    else
      text("year").toIntOption.filter(FourDigits.contains) match
        case Some(number) =>
          val year = Year.of(number)
          Right((year.atDay(1), year.atMonth(Month.DECEMBER).atEndOfMonth))
        case None => Left(Vector(Field.From -> "Year is a year of four digits"))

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
