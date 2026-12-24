package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.Path
import java.time.ZoneId

import scala.util.Try

import cats.data.Validated
import cats.syntax.all.*
import com.monovore.decline.{Command, Opts}
import ua.org.wikimedia.mediawiki4s.bots.metrics.Options

/** The command line: the arguments read into the [[Options]] of a run. */
object CommandLine:
  private val Name = "metrics"
  private val Header = "Counts a year's activities from the register that staff keep."
  private val FourDigits = 1000 to 9999

  /** Why there are no options: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** The options that `args` ask for, or what to show instead. */
  def parse(args: Seq[String], defaultCache: Path): Either[Stop, Options] =
    Command(Name, Header)(options(defaultCache))
      .parse(args, Map.empty)
      .left
      .map(help => Stop(help.toString, help.errors.isEmpty))

  private def options(defaultCache: Path): Opts[Options] =
    val year = Opts
      .option[Int]("year", "count the activities that start in this year", metavar = "yyyy")
      .validate("--year is a year of four digits")(FourDigits.contains)
    val zone = Opts
      .option[String](
        "zone",
        "the time zone of the register's days, as Europe/Paris; UTC without it",
        metavar = "zone"
      )
      .mapValidated(text =>
        Validated
          .fromOption(
            Try(ZoneId.of(text)).toOption,
            "--zone is a time zone's name, as Europe/Paris or +02:00"
          )
          .toValidatedNel
      )
      .orNone
    (
      year,
      Opts.option[Path]("register", "the register of activities (TSV)"),
      Opts.option[Path]("rules", "who counts, where it differs from the built-in rules").orNone,
      Opts.option[Path]("decisions", "a differences.tsv with what a person decided").orNone,
      Opts.option[Path]("not-people", "names that are not people, one a line").orNone,
      zone,
      Opts.option[Path]("out", "the folder the report is written to"),
      Opts
        .option[Path]("cache", "the folder that keeps the wikis' answers")
        .withDefault(defaultCache),
      Opts.flag("keep", "reuse kept answers however old they are").orFalse
    ).mapN(Options.apply)
