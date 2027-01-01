package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.nio.file.Path
import java.time.LocalDate

import scala.util.Try

import cats.data.{NonEmptyList, Validated, ValidatedNel}
import cats.syntax.all.*
import com.monovore.decline.{Command, Help, Opts}
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.CardSvg
import ua.org.wikimedia.mediawiki4s.pageviews.Dumps

/** What a command line asks for. */
enum Invocation:
  /** A count of `options`, written as the options say. */
  case Count(options: Options)

  /** The local UI (`popular ui`), opened in the browser unless `--no-browser` is given;
    * `signInFromInput` (`--sign-in-from-input`, only without a browser) has the sign-in kept by the
    * program that started it ([[Pipes]]).
    */
  case Ui(browser: Boolean, signInFromInput: Boolean)

/** The command line: the arguments read into an [[Invocation]], a count's with the rules' refusals
  * named as flags.
  */
object CommandLine:
  private val December = 12

  /** Asked for anywhere, the help is the answer: decline adds the line's other errors to it. */
  private val HelpFlags = Set("--help", "-h")
  private val FourDigits = 1000 to 9999

  /** Why there are no options: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** A setting as the command line names it. */
  private def flagName(field: Field): String = field match
    case Field.Wiki         => "--wiki"
    case Field.From         => "--from"
    case Field.To           => "--to"
    case Field.Top          => "--top"
    case Field.MinViews     => "--min-views"
    case Field.Spare        => "--spare"
    case Field.FlagBelow    => "--flag-mobile-below"
    case Field.FlagAbove    => "--flag-mobile-above"
    case Field.Connections  => "--connections"
    case Field.CardRows     => "--card-rows"
    case Field.BarWidth     => "--bar-width"
    case Field.ReviewIn     => "--review"
    case Field.ReviewOut    => "--review-out"
    case Field.Out          => "--out"
    case Field.Cards        => "the cards' files"
    case Field.PublishList  => "--publish-list"
    case Field.PublishCards => "--publish-cards"
    case Field.CardPrefix   => "--card-prefix"
    case Field.CardLicence  => "--card-licence"
    case Field.CardCategory => "--card-category"

  /** The options when they break no rule, else every refusal with the command line's names. */
  private def checked(options: Options, today: LocalDate): ValidatedNel[String, Options] =
    NonEmptyList
      .fromList(Options.problems(options, today).map(_.text(flagName)).toList)
      .fold(options.validNel[String])(_.invalid[Options])

  private val Name = "popular"
  private val Header = "The most read articles of a Wikimedia wiki over a period."
  private val UiWord = "ui"

  /** What `args` ask for, or what to show instead: `ui` is the local UI, whose options are
    * `--no-browser` and `--sign-in-from-input`, and any other line a count. A count's line is read
    * by the count's command alone, so its errors and usage are the count's, as before the `ui`
    * command; the help asked for on a line with nothing wrong names both. `today` is the current
    * day in UTC, whose views are not counted yet.
    */
  def parse(args: Seq[String], today: LocalDate, defaultCache: Path): Either[Stop, Invocation] =
    val count = countOptions(today, defaultCache)
    val whole = Command(Name, Header)(ui.orElse(count.map(Invocation.Count(_))))
    def stop(help: Help): Stop =
      Stop(help.toString, help.errors.isEmpty || args.exists(HelpFlags.contains))
    if args.headOption.contains(UiWord) then whole.parse(args, Map.empty).left.map(stop)
    else
      Command(Name, Header)(count)
        .parse(args, Map.empty)
        .map(Invocation.Count(_))
        .left
        .map(help =>
          // The help names both commands only when nothing on the line is wrong.
          if help.errors.isEmpty then Stop(Help.fromCommand(whole).toString, helpWanted = true)
          else stop(help)
        )

  private val ui: Opts[Invocation] =
    Opts.subcommand(
      UiWord,
      "start the local UI in the browser: the count, the review, the cards and the files"
    )(
      (
        Opts
          .flag(
            "no-browser",
            "for a program that shows the page itself: open no browser, print the address alone " +
              "on the standard output and stop when the standard input closes"
          )
          .orTrue,
        Opts
          .flag(
            "sign-in-from-input",
            "with --no-browser, for a program that keeps the sign-in: give it the sign-in's " +
              "token on the standard output, and take the kept one from the standard input"
          )
          .orFalse
      ).tupled.mapValidated {
        case (true, true)         => "--sign-in-from-input needs --no-browser".invalidNel
        case (browser, fromInput) => Invocation.Ui(browser, fromInput).validNel
      }
    )

  private def countOptions(today: LocalDate, defaultCache: Path): Opts[Options] =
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
      cardsAndPublish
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
            (cards, publish)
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
          cards,
          publish
        )
    }.mapValidated(checked(_, today))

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

  private val cardPublish: Opts[Option[CardPublish]] =
    (
      Opts.flag("publish-cards", "upload the cards to Wikimedia Commons").orFalse,
      Opts
        .option[String]("card-prefix", "what the cards' file names start with", metavar = "text")
        .orNone,
      Opts
        .option[String](
          "card-licence",
          s"the licence template on Commons (${CardPublish.DefaultLicence})",
          metavar = "template"
        )
        .orNone,
      Opts
        .options[String](
          "card-category",
          "a category on Commons for the cards, with or without Category: (repeatable)",
          metavar = "name"
        )
        .orEmpty,
      Opts.flag("replace-cards", "upload over files that are there already").orFalse
    ).tupled.mapValidated {
      case (true, prefix, licence, categories, replace) =>
        val template = licence.getOrElse(CardPublish.DefaultLicence)
        Some(CardPublish(prefix, template, categories.toVector, replace)).validNel
      case (false, None, None, Nil, false) => None.validNel
      case _                               =>
        ("--card-prefix, --card-licence, --card-category and --replace-cards need " +
          "--publish-cards").invalidNel
    }

  private val publish: Opts[Option[Publish]] =
    (
      Opts
        .option[String](
          "publish-list",
          "publish the list on this page of the wiki",
          metavar = "page"
        )
        .orNone,
      cardPublish,
      Opts.flag("confirm", "publish: without it, only show what would be published").orFalse
    ).tupled.mapValidated {
      case (None, None, true)  => "--confirm needs --publish-list or --publish-cards".invalidNel
      case (None, None, false) => None.validNel
      case (listPage, cards, confirm) => Some(Publish(listPage, cards, confirm)).validNel
    }

  /** The cards written and what is published, whose cards are the written ones. */
  private val cardsAndPublish: Opts[(Option[CardOptions], Option[Publish])] =
    (cards, publish).tupled.mapValidated {
      case (None, Some(Publish(_, Some(_), _))) => "--publish-cards needs --cards".invalidNel
      case both                                 => both.validNel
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
      .option[Int]("top", s"how many articles (${Options.DefaultTop.toString})", metavar = "n")
      .map(Selection.Top(_))
    val atLeast = Opts
      .option[Long]("min-views", "every article with at least so many views", metavar = "n")
      .map(Selection.AtLeast(_))
    top.orElse(atLeast).withDefault(Selection.Top(Options.DefaultTop))

  /** The list's articles with the spare ones counted beyond `--top`; none with `--min-views`. */
  private val selectionAndSpare: Opts[(Selection, Int)] =
    val spare = Opts
      .option[Int](
        "spare",
        s"articles counted beyond --top for the review to leave out (${Options.DefaultSpare.toString})",
        metavar = "n"
      )
      .orNone
    (selection, spare).tupled.mapValidated {
      case (top: Selection.Top, asked) => (top, asked.getOrElse(Options.DefaultSpare)).validNel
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
      .option[Int](
        "connections",
        s"connections to the dumps at once (${most.toString}, the site's cap)"
      )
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
