package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Path
import java.time.LocalDate

import scala.util.Try

import cats.data.{Validated, ValidatedNel}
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
  * @param names
  *   a file of display names: a title, a tab, the name
  * @param barWidth
  *   the longest bar of the Figma template the sheet fills, in pixels; the square card's when
  *   `None`
  * @param rows
  *   the rows a card holds, one of [[CardSvg.RowRange]]
  */
final case class CardOptions(folder: Path, names: Option[Path], barWidth: Option[Int], rows: Int)

/** What was asked for on the command line.
  *
  * @param wiki
  *   the wiki as the dumps name it: its language code and project, `{language}.{project}`
  * @param exclusions
  *   a file of titles to leave out, beside the wiki's own list
  * @param wikiExclusions
  *   whether the list kept for the wiki in the bot's resources applies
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
    allTraffic: Boolean,
    exclusions: Option[Path],
    wikiExclusions: Boolean,
    flag: MobileFlag,
    format: Format,
    out: Option[Path],
    cache: Path,
    connections: Int,
    cards: Option[CardOptions]
)

object Options:
  private val DefaultTop = 50
  private val December = 12

  /** Asked for anywhere, the help is the answer: decline adds the line's other errors to it. */
  private val HelpFlags = Set("--help", "-h")
  private val FourDigits = 1000 to 9999
  private val WikiName = "[a-z][a-z-]*\\.wik[a-z]+".r

  /** Why there are no options: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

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
        period(today),
        selection,
        Opts
          .flag("all-traffic", "also count views by crawlers and scripts (REST API, slower)")
          .orFalse,
        Opts
          .option[Path]("exclude", "file of titles to leave out: title, a tab, the reason")
          .orNone,
        Opts
          .flag("no-default-exclusions", "leave out the list of titles kept for the wiki")
          .orTrue,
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
              selection,
              all,
              exclude,
              kept,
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
            all,
            exclude,
            kept,
            flag,
            format,
            out,
            cache,
            connections,
            cards
          )
      }.validate("--out is one of the files --cards writes: give the list another place")(
        listApart
      ).validate("--card-rows is at most --top")(rowsWithinTop)
    )

  /** Whether a card holds no more rows than the list has. */
  private def rowsWithinTop(options: Options): Boolean =
    (options.selection, options.cards) match
      case (Selection.Top(count), Some(card)) => card.rows <= count
      case _                                  => true

  /** Whether the list's file is none of the files of the cards, which would replace it. */
  private def listApart(options: Options): Boolean =
    val cardFiles = options.cards.toVector
      .flatMap(card => Cards.files(card.folder))
      .map(_.toAbsolutePath.normalize)
    options.out.forall(out => !cardFiles.contains(out.toAbsolutePath.normalize))

  private val cards: Opts[Option[CardOptions]] =
    (
      Opts.option[Path]("cards", "write SVG cards of the top 10 and a sheet to this folder").orNone,
      Opts
        .option[Path]("names", "file of display names for the cards: title, a tab, the name")
        .orNone,
      Opts
        .option[Int](
          "bar-width",
          "the longest bar of the Figma template, in pixels",
          metavar = "px"
        )
        .validate("--bar-width is at least 1")(_ >= 1)
        .orNone,
      Opts
        .option[Int](
          "card-rows",
          s"the rows of a card (${CardSvg.DefaultRows.toString})",
          metavar = "n"
        )
        .validate(
          s"--card-rows is ${CardSvg.RowRange.start.toString} to ${CardSvg.RowRange.end.toString}: " +
            "more would set the names too small"
        )(CardSvg.RowRange.contains)
        .orNone
    ).tupled.mapValidated {
      case (Some(folder), names, width, rows) =>
        Some(CardOptions(folder, names, width, rows.getOrElse(CardSvg.DefaultRows))).validNel
      case (None, None, None, None) => None.validNel
      case _ => "--names, --bar-width and --card-rows need --cards".invalidNel
    }

  private val wiki: Opts[String] =
    Opts
      .option[String]("wiki", "the wiki: {language}.{project}", metavar = "name")
      .validate("--wiki is a language code and a project, {language}.{project}")(WikiName.matches)

  private def date(name: String, help: String): Opts[LocalDate] =
    Opts
      .option[String](name, help, metavar = "yyyy-mm-dd")
      .mapValidated(text =>
        Validated
          .fromOption(Try(LocalDate.parse(text)).toOption, s"--$name is a date")
          .toValidatedNel
      )

  private def period(today: LocalDate): Opts[(LocalDate, LocalDate)] =
    val year = Opts
      .option[Int]("year", "a whole year", metavar = "yyyy")
      .validate("--year is a year of four digits")(FourDigits.contains)
      .map(y => (LocalDate.of(y, 1, 1), LocalDate.of(y, December, 1).plusMonths(1).minusDays(1)))
    val dates = (date("from", "the first day"), date("to", "the last day")).tupled
    year.orElse(dates).mapValidated(checked(_, today))

  private def checked(
      period: (LocalDate, LocalDate),
      today: LocalDate
  ): ValidatedNel[String, (LocalDate, LocalDate)] =
    val (from, to) = period
    (
      Validated.condNel(
        !from.isBefore(DumpFile.Earliest),
        from,
        s"page views are counted from ${DumpFile.Earliest.toString}"
      ),
      Validated.condNel(!to.isBefore(from), to, "the last day is before the first"),
      Validated.condNel(
        to.isBefore(today),
        to,
        s"the period must end before today, ${today.toString} (UTC); give --from and --to"
      )
    ).mapN((first, last, _) => (first, last))

  private val selection: Opts[Selection] =
    val top = Opts
      .option[Int]("top", s"how many articles ($DefaultTop)", metavar = "n")
      .validate("--top is at least 1")(_ >= 1)
      .map(Selection.Top(_))
    val atLeast = Opts
      .option[Long]("min-views", "every article with at least so many views", metavar = "n")
      .validate("--min-views is at least 1")(_ >= 1)
      .map(Selection.AtLeast(_))
    top.orElse(atLeast).withDefault(Selection.Top(DefaultTop))

  private def percent(name: String, help: String, default: Int): Opts[Int] =
    Opts
      .option[Int](name, s"$help (${default.toString})", metavar = "percent")
      .withDefault(default)
      .validate(s"--$name is a whole percent, 0 to 100")(MobileFlag.Range.contains)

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
      .validate("--flag-mobile-below is less than --flag-mobile-above")(f => f.below < f.above)

  private val connections: Opts[Int] =
    val most = Dumps.SiteConnections
    Opts
      .option[Int]("connections", s"connections to the dumps at once ($most, the site's cap)")
      .withDefault(most)
      .validate(s"--connections is 1 to $most: the dumps' site blocks more")((1 to most).contains)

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
