package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.IOException
import java.nio.file.{Files, Path}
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
  * @param barWidth
  *   the longest bar of the Figma template the sheet fills, in pixels; the square card's when
  *   `None`
  * @param rows
  *   the rows a card holds, one of [[CardSvg.RowRange]]
  */
final case class CardOptions(folder: Path, barWidth: Option[Int], rows: Int)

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
  private val DefaultTop = 50
  private val DefaultSpare = 50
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
      }.validate(
        "--out, --review-out and the cards' files are all different, and --review is none of " +
          "them but --review-out: give each its place"
      )(
        filesApart
      ).validate("--card-rows is at most --top")(rowsWithinTop)
    )

  /** Whether a card holds no more rows than the list has. */
  private def rowsWithinTop(options: Options): Boolean =
    (options.selection, options.cards) match
      case (Selection.Top(count), Some(card)) => card.rows <= count
      case _                                  => true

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
      case (Some(folder), width, rows) =>
        Some(CardOptions(folder, width, rows.getOrElse(CardSvg.DefaultRows))).validNel
      case (None, None, None) => None.validNel
      case _                  => "--bar-width and --card-rows need --cards".invalidNel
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

  /** The list's articles with the spare ones counted beyond `--top`; none with `--min-views`. */
  private val selectionAndSpare: Opts[(Selection, Int)] =
    val spare = Opts
      .option[Int](
        "spare",
        s"articles counted beyond --top for the review to leave out (${DefaultSpare.toString})",
        metavar = "n"
      )
      .validate("--spare is at least 0")(_ >= 0)
      .orNone
    (selection, spare).tupled.mapValidated {
      case (top: Selection.Top, asked) =>
        val spare = asked.getOrElse(DefaultSpare)
        if top.count.toLong + spare > Int.MaxValue then
          "--top and --spare together are too many articles".invalidNel
        else (top, spare).validNel
      case (atLeast: Selection.AtLeast, None) => (atLeast, 0).validNel
      case (_: Selection.AtLeast, Some(_))    =>
        "--spare goes with --top, not --min-views: the list is every article above it".invalidNel
    }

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
