package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Path
import java.util.Locale

import scala.concurrent.duration.FiniteDuration

import ua.org.wikimedia.mediawiki4s.apidocs.SnippetOptions

/** How rows are written to stdout. */
private[mediawiki4s] enum Output:
  case Jsonl, Json, Table, Csv

  /** The name `-o` takes. */
  def name: String = toString.toLowerCase(Locale.ROOT)

private[mediawiki4s] object Output:

  /** The format of this name (`jsonl`, `json`, `table`, `csv`). */
  def of(name: String): Option[Output] = values.find(_.name == name)

/** How much of each exchange `--trace` shows. */
private[mediawiki4s] enum TraceLevel:
  case Off, Exchanges, Bodies

/** The tool's options, the same for every command.
  *
  * @param wiki
  *   `--wiki`, else the variable `MWX_WIKI`
  * @param output
  *   `-o`; `None` chooses by whether stdout is a terminal
  * @param rows
  *   `--rows`, at least 1; never set with `all`
  * @param printCode
  *   how `--print-code` writes the request: `Help.CodeOptions` (typed where a binding can), with
  *   `=raw` `Help.RawCodeOptions`; `None` without it
  */
private[mediawiki4s] final case class Options(
    wiki: Option[String],
    output: Option[Output],
    rows: Option[Int],
    all: Boolean,
    resume: Option[String],
    raw: Boolean,
    trace: TraceLevel,
    explain: Boolean,
    check: Boolean,
    highLimits: Boolean,
    printCode: Option[SnippetOptions],
    confirm: Boolean,
    noLogin: Boolean,
    unknown: Boolean,
    help: Boolean,
    version: Boolean,
    cache: Option[Path],
    cacheAge: Option[FiniteDuration]
)

/** A tool option as help and completion show it: its long name, its short one, the form of its
  * value (`None` for a flag) and what it does.
  */
private[mediawiki4s] final case class ToolOption(
    long: String,
    short: Option[Char],
    value: Option[String],
    help: String
):

  /** `--long`. */
  def flag: String = Options.LongMark + long

private[mediawiki4s] object Options:

  /** What starts a long option's name. */
  val LongMark: String = "--"

  /** No option given. */
  val Default: Options = Options(
    wiki = None,
    output = None,
    rows = None,
    all = false,
    resume = None,
    raw = false,
    trace = TraceLevel.Off,
    explain = false,
    check = false,
    highLimits = false,
    printCode = None,
    confirm = false,
    noLogin = false,
    unknown = false,
    help = false,
    version = false,
    cache = None,
    cacheAge = None
  )

  val Wiki: ToolOption = ToolOption(
    "wiki",
    None,
    Some("{host|endpoint|alias}"),
    "the wiki: a host (example.org), an api.php address or an alias; else MWX_WIKI"
  )
  val OutputFormat: ToolOption = ToolOption(
    "output",
    Some('o'),
    Some(Output.values.map(_.name).mkString("|")),
    "the format of the rows: table on a terminal, else jsonl"
  )
  val Rows: ToolOption =
    ToolOption("rows", None, Some("{n}"), "stop after n rows, with a resume token on stderr")
  val All: ToolOption =
    ToolOption("all", None, None, "read to the end (without it or --rows: the first answer)")
  val Resume: ToolOption =
    ToolOption("resume", None, Some("'{token}'"), "go on from the resume token a read printed")
  val Raw: ToolOption =
    ToolOption("raw", None, None, "one row per answer, as the wiki sent it, nothing merged")
  val Trace: ToolOption = ToolOption(
    "trace",
    None,
    None,
    "show each exchange on stderr, secrets redacted; --trace=bodies shows the bodies too"
  )
  val Explain: ToolOption = ToolOption(
    "explain",
    None,
    None,
    "check the request against the recorded parameters, say what is wrong, then send it"
  )
  val Check: ToolOption = ToolOption(
    "check",
    None,
    None,
    "check the request without a wiki; exit 1 when the wiki would refuse it"
  )
  val HighLimits: ToolOption = ToolOption(
    "high-limits",
    None,
    None,
    "check with the limits of an account that has apihighlimits"
  )
  val PrintCode: ToolOption = ToolOption(
    "print-code",
    None,
    None,
    "print the request as Scala code, typed where a binding can (=raw: over the params classes); " +
      "send nothing"
  )

  /** The one value `--print-code=` takes: the raw form, over the params classes. */
  val RawCode: String = "raw"

  val Confirm: ToolOption = ToolOption(
    "confirm",
    None,
    None,
    "send a write; without it a write is a dry run that sends nothing"
  )
  val NoLogin: ToolOption =
    ToolOption("no-login", None, None, "do not log in, even when credentials are set")
  val Unknown: ToolOption = ToolOption(
    "unknown",
    None,
    None,
    "send parameters and values the recorded docs do not know (a newer wiki, an extension)"
  )
  val Cache: ToolOption = ToolOption(
    "cache",
    None,
    Some("{folder}"),
    "keep the answers to reads in the folder, and answer a read asked again from it"
  )
  val CacheAge: ToolOption =
    ToolOption("cache-age", None, Some("{age}"), "how long a kept answer is given: 1d, 12h, 30m")
  val Then: ToolOption = ToolOption(
    "then",
    None,
    None,
    "a next step: its placeholders take the fields of the rows of the step before it"
  )
  val Help: ToolOption =
    ToolOption("help", None, None, "show help; after an action, its parameters")
  val Version: ToolOption =
    ToolOption("version", None, None, "print the version of mwx; send nothing")

  /** Every tool option, in the order help lists them. */
  val Tool: Vector[ToolOption] = Vector(
    Wiki,
    OutputFormat,
    Rows,
    All,
    Resume,
    Raw,
    Trace,
    Explain,
    Check,
    HighLimits,
    PrintCode,
    Confirm,
    NoLogin,
    Unknown,
    Cache,
    CacheAge,
    Then,
    Help,
    Version
  )

  /** The hidden flag that `--trace=bodies` becomes before the options are parsed. */
  val TraceBodies: String = "trace-bodies"

  /** The variable that names the wiki when `--wiki` is not given. */
  val WikiVariable: String = "MWX_WIKI"
