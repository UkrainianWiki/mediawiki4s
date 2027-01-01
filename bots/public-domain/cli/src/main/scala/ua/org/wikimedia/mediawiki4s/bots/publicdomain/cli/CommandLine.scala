package ua.org.wikimedia.mediawiki4s.bots.publicdomain.cli

import java.nio.file.Path

import cats.syntax.all.*
import com.monovore.decline.{Command, Opts}

/** What a command line asks for. */
enum Invocation:

  /** Read the sources for the list of `year` and keep what was read; the `Include` lines of
    * `decisions` add their items, and `wikidata`, the folder of the links and dates of Wikidata's
    * dump, the year's dead that uk.wikipedia's category lacks.
    */
  case Prepare(year: Int, decisions: Option[Path], wikidata: Option[Path])

  /** Write the list of `year` and what goes with it into `out`, the press sheet with the first
    * `top` rows.
    */
  case ListOf(year: Int, decisions: Option[Path], top: Int, out: Path)

/** The command line: the arguments read into an [[Invocation]]. */
object CommandLine:

  private val HelpFlags = Set("--help", "-h")

  /** No list is made for an earlier year: it is a slip of the keys. */
  private val FirstYear = 1900

  /** How many rows the press sheet takes without `--top`. */
  private val DefaultTop = 40

  private val OutPrefix = "public-domain-"

  /** Why there is no invocation: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** What `args` ask for, or what to show instead. */
  def parse(args: Vector[String]): Either[Stop, Invocation] =
    Command("public-domain", "The authors whose works become free in Ukraine in a year.")(
      commands
    )
      .parse(args, Map.empty)
      .left
      .map(help => Stop(help.toString, help.errors.isEmpty || args.exists(HelpFlags.contains)))

  private val year: Opts[Int] =
    Opts
      .option[Int]("year", "the year on whose 1 January the works become free", metavar = "yyyy")
      .validate(s"--year is at least ${FirstYear.toString}")(_ >= FirstYear)

  private val decisions: Opts[Option[Path]] =
    Opts.option[Path]("decisions", "what a person has decided, a TSV file").orNone

  private val wikidata: Opts[Option[Path]] =
    Opts
      .option[Path](
        "wikidata",
        "the folder of the links and dates of a dump of Wikidata: adds the year's dead who have " +
          "an article in uk.wikipedia or a tie to Ukraine"
      )
      .orNone

  private val top: Opts[Int] =
    Opts
      .option[Int](
        "top",
        s"so many rows in the press sheet (${DefaultTop.toString})",
        metavar = "n"
      )
      .validate("--top is at least 1")(_ >= 1)
      .withDefault(DefaultTop)

  private val out: Opts[Option[Path]] =
    Opts.option[Path]("out", s"the folder to write to (${OutPrefix}yyyy)").orNone

  private val prepare: Opts[Invocation] =
    Opts.subcommand(
      "prepare",
      "read uk.wikipedia, uk.wikisource, Wikidata and Commons for a year's list, and keep it"
    )((year, decisions, wikidata).mapN(Invocation.Prepare(_, _, _)))

  private val list: Opts[Invocation] =
    Opts.subcommand(
      "list",
      "write the list, the review table, the press sheet and the leads from a kept run, without " +
        "the network"
    )(
      (year, decisions, top, out).mapN { (year, decisions, top, out) =>
        val folder = out.getOrElse(Path.of(OutPrefix + year.toString))
        Invocation.ListOf(year, decisions, top, folder)
      }
    )

  private val commands: Opts[Invocation] = prepare.orElse(list)
