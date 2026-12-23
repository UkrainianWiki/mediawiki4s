package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.util.Try

import cats.data.{NonEmptyList, Validated, ValidatedNel}
import cats.syntax.all.*
import com.monovore.decline.{Command, Opts}
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, Cards}
import ua.org.wikimedia.mediawiki4s.pageviews.{DumpFile, Dumps}

/** How the list is written. */
enum Format:
  case Text, Wiki, Tsv

/** The cards to write beside the list.
  *
  * @param folder
  *   where the four SVG cards and the sheet go
  * @param barWidth
  *   the longest bar of the Figma template the sheet fills, in pixels; the square card's when
  *   `None`
  * @param rows
  *   the rows a card holds, one of [[CardSvg.RowRange]]
  */
final case class CardOptions(folder: Path, barWidth: Option[Int], rows: Int)

/** A setting a rule is about; each front end names it its own way. */
enum Field:
  case Wiki, From, To, Top, MinViews, Spare, FlagBelow, FlagAbove, Connections, CardRows,
    BarWidth, ReviewIn, ReviewOut, Out, Cards

/** A rule a value of [[Options]] breaks.
  *
  * @param fields
  *   the settings it is about
  * @param text
  *   the refusal, given each setting's name
  */
final case class Problem(fields: Vector[Field], text: (Field => String) => String)

/** What was asked for on the command line.
  *
  * @param wiki
  *   the wiki as the dumps name it: its language code and project, `{language}.{project}`
  * @param selection
  *   the articles of the published list
  * @param spare
  *   the articles counted beyond `--top`, to fill the places of those the review leaves out; 0 with
  *   `--min-views`
  * @param review
  *   the review table to apply: what to leave out, and the cards' names
  * @param reviewOut
  *   where the review table is written, filled with this count
  * @param flag
  *   the mobile shares that mark an article for a person to look at
  * @param out
  *   where the list goes; the standard output when `None`
  * @param connections
  *   connections to the dumps' site at once, at most the site's cap
  * @param cards
  *   the cards to write, when asked for
  */
final case class Options(
    wiki: String,
    from: LocalDate,
    to: LocalDate,
    selection: Selection,
    spare: Int,
    allTraffic: Boolean,
    review: Option[Path],
    reviewOut: Option[Path],
    flag: MobileFlag,
    format: Format,
    out: Option[Path],
    cache: Path,
    connections: Int,
    cards: Option[CardOptions]
):
  /** The articles to count: the list's and the spare ones. */
  def counted: Selection = selection match
    case Selection.Top(count) => Selection.Top(count + spare)
    case atLeast              => atLeast

object Options:
  /** The articles of a list unless `--top` or `--min-views` say otherwise. */
  val DefaultTop: Int = 50

  /** The articles counted beyond `--top` unless asked otherwise. */
  val DefaultSpare: Int = 50
  private val December = 12

  /** Asked for anywhere, the help is the answer: decline adds the line's other errors to it. */
  private val HelpFlags = Set("--help", "-h")
  private val FourDigits = 1000 to 9999
  private val WikiName = "[a-z][a-z-]*\\.wik[a-z]+".r

  /** Why there are no options: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** The rules `options` breaks, in the order below; none when it may run. `today` is the current
    * day in UTC.
    */
  def problems(options: Options, today: LocalDate): Vector[Problem] =
    val top = options.selection match
      case Selection.Top(count) => Some(count)
      case _                    => None
    val minViews = options.selection match
      case Selection.AtLeast(views) => Some(views)
      case _                        => None
    val cardRows = options.cards.map(_.rows)
    val barWidth = options.cards.flatMap(_.barWidth)
    val below = options.flag.below
    val above = options.flag.above
    val most = Dumps.SiteConnections
    Vector(
      rule(!WikiName.matches(options.wiki), Field.Wiki)(name =>
        s"${name(Field.Wiki)} is a language code and a project, {language}.{project}"
      ),
      rule(options.from.isBefore(DumpFile.Earliest), Field.From)(_ =>
        s"page views are counted from ${DumpFile.Earliest.toString}"
      ),
      rule(options.to.isBefore(options.from), Field.From, Field.To)(_ =>
        "the last day is before the first"
      ),
      rule(!options.to.isBefore(today), Field.From, Field.To)(name =>
        s"the period must end before today, ${today.toString} (UTC); give ${name(Field.From)} " +
          s"and ${name(Field.To)}"
      ),
      rule(top.exists(_ < 1), Field.Top)(name => s"${name(Field.Top)} is at least 1"),
      rule(minViews.exists(_ < 1), Field.MinViews)(name =>
        s"${name(Field.MinViews)} is at least 1"
      ),
      rule(options.spare < 0, Field.Spare)(name => s"${name(Field.Spare)} is at least 0"),
      rule(top.exists(_.toLong + options.spare > Int.MaxValue), Field.Top, Field.Spare)(name =>
        s"${name(Field.Top)} and ${name(Field.Spare)} together are too many articles"
      ),
      percentRule(below, Field.FlagBelow),
      percentRule(above, Field.FlagAbove),
      rule(
        MobileFlag.Range.contains(below) && MobileFlag.Range.contains(above) && below >= above,
        Field.FlagBelow,
        Field.FlagAbove
      )(name => s"${name(Field.FlagBelow)} is less than ${name(Field.FlagAbove)}"),
      rule(options.connections < 1 || options.connections > most, Field.Connections)(name =>
        s"${name(Field.Connections)} is 1 to ${most.toString}: the dumps' site blocks more"
      ),
      rule(cardRows.exists(!CardSvg.RowRange.contains(_)), Field.CardRows)(name =>
        s"${name(Field.CardRows)} is ${CardSvg.RowRange.start.toString} to " +
          s"${CardSvg.RowRange.end.toString}: more would set the names too small"
      ),
      rule(
        cardRows.exists(rows =>
          CardSvg.RowRange.contains(rows) && top.exists(count => count >= 1 && rows > count)
        ),
        Field.CardRows,
        Field.Top
      )(name => s"${name(Field.CardRows)} is at most ${name(Field.Top)}"),
      rule(barWidth.exists(_ < 1), Field.BarWidth)(name =>
        s"${name(Field.BarWidth)} is at least 1"
      ),
      rule(!filesApart(options), Field.Out, Field.ReviewOut, Field.ReviewIn, Field.Cards)(name =>
        s"${name(Field.Out)}, ${name(Field.ReviewOut)} and ${name(Field.Cards)} are all " +
          s"different, and ${name(Field.ReviewIn)} is none of them but " +
          s"${name(Field.ReviewOut)}: give each its place"
      )
    ).flatten

  private def rule(broken: Boolean, fields: Field*)(
      text: (Field => String) => String
  ): Option[Problem] =
    Option.when(broken)(Problem(fields.toVector, text))

  private def percentRule(share: Int, field: Field): Option[Problem] =
    rule(!MobileFlag.Range.contains(share), field)(name =>
      s"${name(field)} is a whole percent, 0 to 100"
    )

  /** A setting as the command line names it. */
  private def flagName(field: Field): String = field match
    case Field.Wiki        => "--wiki"
    case Field.From        => "--from"
    case Field.To          => "--to"
    case Field.Top         => "--top"
    case Field.MinViews    => "--min-views"
    case Field.Spare       => "--spare"
    case Field.FlagBelow   => "--flag-mobile-below"
    case Field.FlagAbove   => "--flag-mobile-above"
    case Field.Connections => "--connections"
    case Field.CardRows    => "--card-rows"
    case Field.BarWidth    => "--bar-width"
    case Field.ReviewIn    => "--review"
    case Field.ReviewOut   => "--review-out"
    case Field.Out         => "--out"
    case Field.Cards       => "the cards' files"

  /** The options when they break no rule, else every refusal with the command line's names. */
  private def checked(options: Options, today: LocalDate): ValidatedNel[String, Options] =
    NonEmptyList
      .fromList(problems(options, today).map(_.text(flagName)).toList)
      .fold(options.validNel[String])(_.invalid[Options])

  /** The options of `args`, or what to show instead. `today` is the current day in UTC, whose views
    * are not counted yet.
    */
  def parse(args: Seq[String], today: LocalDate, defaultCache: Path): Either[Stop, Options] =
    command(today, defaultCache)
      .parse(args, Map.empty)
      .left
      .map(help => Stop(help.toString, help.errors.isEmpty || args.exists(HelpFlags.contains)))

  private def command(today: LocalDate, defaultCache: Path) =
    Command("popular", "The most read articles of a Wikimedia wiki over a period.")(
      (
        wiki,
        period,
        selectionAndSpare,
        Opts
          .flag("all-traffic", "also count views by crawlers and scripts (REST API, slower)")
          .orFalse,
        Opts
          .option[Path]("review", "the review table: what to leave out, the cards' names")
          .orNone,
        Opts
          .option[Path]("review-out", "write the review table, filled with this count, here")
          .orNone,
        flag,
        format,
        Opts.option[Path]("out", "write the list to this file").orNone,
        Opts
          .option[Path]("cache", "folder for the counted parts of the dumps")
          .withDefault(defaultCache),
        connections,
        cards
      ).mapN {
        case (
              wiki,
              (from, to),
              (selection, spare),
              all,
              review,
              reviewOut,
              flag,
              format,
              out,
              cache,
              connections,
              cards
            ) =>
          Options(
            wiki,
            from,
            to,
            selection,
            spare,
            all,
            review,
            reviewOut,
            flag,
            format,
            out,
            cache,
            connections,
            cards
          )
      }.mapValidated(checked(_, today))
    )

  /** The file a path names, links followed: its real path when it exists, else its folder's real
    * path with its name, so two paths to one file compare equal.
    */
  private def identity(path: Path): Path =
    val absolute = path.toAbsolutePath.normalize
    def real(p: Path): Option[Path] =
      try Option.when(Files.exists(p))(p.toRealPath())
      catch case _: IOException => None
    real(absolute)
      .orElse(
        Option(absolute.getParent).flatMap(real).map(_.resolve(absolute.getFileName.toString))
      )
      .getOrElse(absolute)

  /** Whether the list, the review table and the cards go to different files, so none replaces
    * another, and none of them replaces the review read in, which may only be the one written.
    */
  private def filesApart(options: Options): Boolean =
    def absolute(path: Path) = identity(path)
    val written = (options.out.toVector ++ options.reviewOut ++
      options.cards.toVector.flatMap(card => Cards.files(card.folder))).map(absolute)
    val review = options.review.map(absolute).filterNot(options.reviewOut.map(absolute).contains)
    written.distinct.size == written.size && review.forall(!written.contains(_))

  private val cards: Opts[Option[CardOptions]] =
    (
      Opts
        .option[Path]("cards", "write SVG cards of the list's first rows and a sheet here")
        .orNone,
      Opts
        .option[Int](
          "bar-width",
          "the longest bar of the Figma template, in pixels",
          metavar = "px"
        )
        .orNone,
      Opts
        .option[Int](
          "card-rows",
          s"the rows of a card (${CardSvg.DefaultRows.toString})",
          metavar = "n"
        )
        .orNone
    ).tupled.mapValidated {
      case (Some(folder), width, rows) =>
        Some(CardOptions(folder, width, rows.getOrElse(CardSvg.DefaultRows))).validNel
      case (None, None, None) => None.validNel
      case _                  => "--bar-width and --card-rows need --cards".invalidNel
    }

  private val wiki: Opts[String] =
    Opts.option[String]("wiki", "the wiki: {language}.{project}", metavar = "name")

  private def date(name: String, help: String): Opts[LocalDate] =
    Opts
      .option[String](name, help, metavar = "yyyy-mm-dd")
      .mapValidated(text =>
        Validated
          .fromOption(Try(LocalDate.parse(text)).toOption, s"--$name is a date")
          .toValidatedNel
      )

  private val period: Opts[(LocalDate, LocalDate)] =
    val year = Opts
      .option[Int]("year", "a whole year", metavar = "yyyy")
      .validate("--year is a year of four digits")(FourDigits.contains)
      .map(y => (LocalDate.of(y, 1, 1), LocalDate.of(y, December, 1).plusMonths(1).minusDays(1)))
    val dates = (date("from", "the first day"), date("to", "the last day")).tupled
    year.orElse(dates)

  private val selection: Opts[Selection] =
    val top = Opts
      .option[Int]("top", s"how many articles ($DefaultTop)", metavar = "n")
      .map(Selection.Top(_))
    val atLeast = Opts
      .option[Long]("min-views", "every article with at least so many views", metavar = "n")
      .map(Selection.AtLeast(_))
    top.orElse(atLeast).withDefault(Selection.Top(DefaultTop))

  /** The list's articles with the spare ones counted beyond `--top`; none with `--min-views`. */
  private val selectionAndSpare: Opts[(Selection, Int)] =
    val spare = Opts
      .option[Int](
        "spare",
        s"articles counted beyond --top for the review to leave out (${DefaultSpare.toString})",
        metavar = "n"
      )
      .orNone
    (selection, spare).tupled.mapValidated {
      case (top: Selection.Top, asked)        => (top, asked.getOrElse(DefaultSpare)).validNel
      case (atLeast: Selection.AtLeast, None) => (atLeast, 0).validNel
      case (_: Selection.AtLeast, Some(_))    =>
        "--spare goes with --top, not --min-views: the list is every article above it".invalidNel
    }

  private def percent(name: String, help: String, default: Int): Opts[Int] =
    Opts
      .option[Int](name, s"$help (${default.toString})", metavar = "percent")
      .withDefault(default)

  private val flag: Opts[MobileFlag] =
    (
      percent(
        "flag-mobile-below",
        "mark an article with a smaller mobile share",
        MobileFlag.Default.below
      ),
      percent(
        "flag-mobile-above",
        "mark an article with a larger mobile share",
        MobileFlag.Default.above
      )
    ).mapN(MobileFlag(_, _))

  private val connections: Opts[Int] =
    val most = Dumps.SiteConnections
    Opts
      .option[Int]("connections", s"connections to the dumps at once ($most, the site's cap)")
      .withDefault(most)

  private val format: Opts[Format] =
    Opts
      .option[String]("format", "text, wiki (a wikitext table) or tsv (text)")
      .withDefault("text")
      .mapValidated {
        case "text" => Format.Text.validNel
        case "wiki" => Format.Wiki.validNel
        case "tsv"  => Format.Tsv.validNel
        case _      => "--format is text, wiki or tsv".invalidNel
      }
