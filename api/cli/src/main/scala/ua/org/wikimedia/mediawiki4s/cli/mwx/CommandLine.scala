package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Paths
import java.util.concurrent.TimeUnit

import scala.annotation.tailrec
import scala.concurrent.duration.FiniteDuration
import scala.util.Try

import cats.syntax.all.*
import com.monovore.decline.{Command as DeclineCommand, Opts}
import ua.org.wikimedia.mediawiki4s.cli.{Shell, Suggest, UsageError}

/** Reads the command line: the tool options (with decline), anywhere on the line until `--`, and
  * the words, the first of which picks the command.
  */
private[mediawiki4s] object CommandLine:

  val Program: String = "mwx"

  val RequestName: String = "request"
  val WhoAmIName: String = "whoami"
  val HelpName: String = "help"
  val ExamplesName: String = "examples"
  val CompletionName: String = "completion"
  val InstallName: String = "install"

  /** The hidden completion callback; its words are passed through unread. */
  val CompleteName: String = "__complete"

  /** The commands besides the actions, in the order help lists them. */
  val Commands: Vector[String] =
    Vector(RequestName, WhoAmIName, HelpName, ExamplesName, CompletionName)

  /** Ends the tool options: every later word is a parameter. */
  val EndOfOptions: String = "--"

  /** The word that begins the next step of a chain. */
  val ThenWord: String = Options.LongMark + Options.Then.long

  /** The query string of `request` read from stdin. */
  val Stdin: String = "-"

  private val ShortMark = '-'
  private val ValueMark = '='
  private val TraceBodiesWord = "--trace=bodies"
  private val MinRows = 1

  /** A short option alone: its mark and its letter (`-o`). */
  private val ShortLength = 2

  /** What an option starts with. */
  private val OptionMark = "-"

  /** The words of the completion callback before the line: the shell and the index. */
  private val CompleteHead = 2

  /** What decline reads: the options as read and the remaining words. */
  private final case class Given(
      wiki: Option[String],
      output: Option[String],
      rows: Option[Int],
      all: Boolean,
      resume: Option[String],
      raw: Boolean,
      trace: Boolean,
      traceBodies: Boolean,
      explain: Boolean,
      check: Boolean,
      highLimits: Boolean,
      printCode: Option[Option[String]],
      confirm: Boolean,
      noLogin: Boolean,
      unknown: Boolean,
      help: Boolean,
      version: Boolean,
      cache: Option[String],
      cacheAge: Option[String],
      words: List[String]
  )

  private def flag(option: ToolOption): Opts[Boolean] =
    Opts.flag(option.long, option.help).orFalse

  private def valued(option: ToolOption): Opts[Option[String]] =
    option.short
      .fold(Opts.option[String](option.long, option.help))(short =>
        Opts.option[String](option.long, option.help, short.toString)
      )
      .orNone

  private val parser: DeclineCommand[Given] =
    val wiki = Opts
      .option[String](Options.Wiki.long, Options.Wiki.help)
      .orElse(Opts.env[String](Options.WikiVariable, Options.Wiki.help))
      .orNone
    val rows = Opts.option[Int](Options.Rows.long, Options.Rows.help).orNone
    val traceBodies = Opts.flag(Options.TraceBodies, Options.Trace.help).orFalse
    // A flag whose value comes only after `=`: `--print-code` or `--print-code=raw`.
    val printCode = Opts.flagOption[String](Options.PrintCode.long, Options.PrintCode.help).orNone
    val words = Opts.arguments[String]().orEmpty
    DeclineCommand(Program, "a raw MediaWiki API explorer", helpFlag = false)(
      (
        wiki,
        valued(Options.OutputFormat),
        rows,
        flag(Options.All),
        valued(Options.Resume),
        flag(Options.Raw),
        flag(Options.Trace),
        traceBodies,
        flag(Options.Explain),
        flag(Options.Check),
        flag(Options.HighLimits),
        printCode,
        flag(Options.Confirm),
        flag(Options.NoLogin),
        flag(Options.Unknown),
        flag(Options.Help),
        flag(Options.Version),
        valued(Options.Cache),
        valued(Options.CacheAge),
        words
      ).mapN(Given.apply)
    )

  /** The command line `args` (the program's name left out), with the variables of `env` that stand
    * for options (`MWX_WIKI`).
    *
    * `__complete` as the first word passes the rest to the completion callback unread. Otherwise a
    * word starting with `-` is a tool option until `--`; a long option the tool lacks is refused
    * with the nearest names (its value never shown), and the first remaining word picks the
    * command: `request`, `whoami`, `help`, `examples`, `completion install {shell}` or an action of
    * `facts` (with `--unknown`, any word without `=` is taken as an action the docs lack). No word
    * at all is the root help.
    */
  def parse(
      args: Seq[String],
      env: Map[String, String],
      facts: Facts
  ): Either[UsageError, Invocation] =
    args.toVector match
      case CompleteName +: rest => complete(rest).map(Invocation(Options.Default, _))
      case all                  =>
        val parts = steps(all)
        for
          _ <- all
            .find(_.startsWith(s"$ThenWord$ValueMark"))
            .map(_ =>
              UsageError(
                s"$ThenWord takes no value: $Program {action} ... $ThenWord {action} ..."
              )
            )
            .toLeft(())
          _ <- unknownOption(parts.head.toList)
          read <- parser
            .parse(rewrite(parts.head), env)
            .left
            .map(help => UsageError(help.errors.mkString("; ")))
          options <- optionsOf(read)
          command <- commandOf(read.words.toVector, facts, options.unknown)
          chained <- chainOf(command, parts.tail, facts, options.unknown)
        yield Invocation(options, chained)

  /** The line split at each `--then`: the first part, then each later step's words. */
  private def steps(args: Vector[String]): Vector[Vector[String]] =
    args.foldLeft(Vector(Vector.empty[String])) { (parts, word) =>
      if word == ThenWord then parts :+ Vector.empty
      else parts.init :+ (parts.last :+ word)
    }

  /** `command` with the steps after it: each an action and its words, with no option of its own.
    */
  private def chainOf(
      command: Command,
      later: Vector[Vector[String]],
      facts: Facts,
      unknown: Boolean
  ): Either[UsageError, Command] =
    if later.isEmpty then Right(command)
    else
      command match
        case first: Command.Action =>
          later
            .foldLeft[Either[UsageError, Vector[Command.Action]]](Right(Vector.empty)) {
              (sofar, words) => sofar.flatMap(done => stepOf(words, facts, unknown).map(done :+ _))
            }
            .map(Command.Chain(first, _))
        case _ =>
          Left(UsageError(s"a chain begins with an action: $Program {action} ... $ThenWord"))

  private def stepOf(
      words: Vector[String],
      facts: Facts,
      unknown: Boolean
  ): Either[UsageError, Command.Action] =
    words.find(_.startsWith(OptionMark)) match
      case Some(option) =>
        val name = option.takeWhile(_ != ValueMark)
        Left(UsageError(s"a step has no options of its own: put $name before the first $ThenWord"))
      case None =>
        words.headOption match
          case None => Left(UsageError(s"$ThenWord needs a step: {action} name=value..."))
          case Some(action)
              if (facts.action(action).isDefined || unknown) && !action.contains(ValueMark) &&
                !Commands.contains(action) =>
            Right(Command.Action(action, words.tail.map(Word.of)))
          case Some(word) =>
            Left(
              UsageError(s"a step is an action, not $word", Suggest.nearest(word, facts.actions))
            )

  /** `--trace=bodies` before `--` as the hidden flag, so `--trace` stays a plain flag. */
  private def rewrite(args: Vector[String]): Vector[String] =
    val (options, rest) = args.span(_ != EndOfOptions)
    options.map(word =>
      if word == TraceBodiesWord then Options.LongMark + Options.TraceBodies
      else word
    ) ++ rest

  /** The first option before `--` that the tool lacks, as a usage error naming it without a value.
    */
  private def unknownOption(args: List[String]): Either[UsageError, Unit] =
    val longNames = Options.Tool.map(_.long).toSet + Options.TraceBodies
    val shortNames = Options.Tool.flatMap(_.short).toSet
    def takesValue(option: Option[ToolOption]) = option.exists(_.value.isDefined)
    @tailrec
    def scan(rest: List[String]): Either[UsageError, Unit] = rest match
      case Nil | EndOfOptions :: _                           => Right(())
      case word :: tail if word.startsWith(Options.LongMark) =>
        val name = word.drop(Options.LongMark.length).takeWhile(_ != ValueMark)
        if !longNames(name) then
          Left(
            UsageError(
              s"unknown option ${Options.LongMark}$name",
              Suggest.nearest(Options.LongMark + name, Options.Tool.map(_.flag))
            )
          )
        else if takesValue(Options.Tool.find(_.long == name)) && !word.contains(ValueMark) then
          scan(tail.drop(1))
        else scan(tail)
      case word :: tail if word.length > 1 && word.head == ShortMark =>
        val name = word.charAt(1)
        if !shortNames(name) then Left(UsageError(s"unknown option $ShortMark$name"))
        else if takesValue(Options.Tool.find(_.short.contains(name))) && word.length == ShortLength
        then scan(tail.drop(1))
        else scan(tail)
      case _ :: tail => scan(tail)
    scan(args)

  private def optionsOf(read: Given): Either[UsageError, Options] =
    for
      output <- read.output.traverse(name =>
        Output
          .of(name)
          .toRight(
            UsageError(s"unknown output $name", Suggest.nearest(name, Output.values.map(_.name)))
          )
      )
      rows <- read.rows match
        case Some(n) if n < MinRows => Left(UsageError("--rows takes a number of 1 or more"))
        case Some(_) if read.all    => Left(UsageError("--rows and --all exclude each other"))
        case other                  => Right(other)
      (cache, cacheAge) <- cacheOf(read)
      printCode <- read.printCode.traverse {
        case None                  => Right(Help.CodeOptions)
        case Some(Options.RawCode) => Right(Help.RawCodeOptions)
        case Some(_)               =>
          Left(
            UsageError(
              s"${Options.PrintCode.flag} takes no value, or $ValueMark${Options.RawCode}"
            )
          )
      }
    yield Options(
      wiki = read.wiki.filter(_.nonEmpty),
      output = output,
      rows = rows,
      all = read.all,
      resume = read.resume,
      raw = read.raw,
      trace =
        if read.traceBodies then TraceLevel.Bodies
        else if read.trace then TraceLevel.Exchanges
        else TraceLevel.Off,
      explain = read.explain,
      check = read.check,
      highLimits = read.highLimits,
      printCode = printCode,
      confirm = read.confirm,
      noLogin = read.noLogin,
      unknown = read.unknown,
      help = read.help,
      version = read.version,
      cache = cache.map(Paths.get(_)),
      cacheAge = cacheAge
    )

  /** The units of `--cache-age`, by their letter. */
  private val AgeUnits: Map[Char, TimeUnit] =
    Map('d' -> TimeUnit.DAYS, 'h' -> TimeUnit.HOURS, 'm' -> TimeUnit.MINUTES)

  /** `--cache` and `--cache-age`, each refused without the other; the age a whole number of 1 or
    * more and `d`, `h` or `m`.
    */
  private def cacheOf(read: Given): Either[UsageError, (Option[String], Option[FiniteDuration])] =
    (read.cache, read.cacheAge) match
      case (None, None)    => Right((None, None))
      case (Some(_), None) =>
        Left(UsageError(s"${Options.Cache.flag} needs ${Options.CacheAge.flag}"))
      case (None, Some(_)) =>
        Left(UsageError(s"${Options.CacheAge.flag} needs ${Options.Cache.flag}"))
      case (Some(folder), Some(age)) =>
        val amount = age.dropRight(1).toLongOption.filter(_ > 0)
        val unit = age.lastOption.flatMap(AgeUnits.get)
        amount
          .zip(unit)
          .flatMap((n, u) => Try(FiniteDuration(n, u)).toOption)
          .map(age => (Some(folder), Some(age)))
          .toRight(
            UsageError(
              s"${Options.CacheAge.flag} takes a whole number and d, h or m (1d, 12h, 30m), " +
                s"not $age"
            )
          )

  private def commandOf(
      words: Vector[String],
      facts: Facts,
      unknown: Boolean
  ): Either[UsageError, Command] =
    words.headOption.fold[Either[UsageError, Command]](Right(Command.Help(Vector.empty))) { first =>
      val rest = words.tail
      first match
        case RequestName =>
          rest match
            case Vector(Stdin)     => Right(Command.Request(None))
            case Vector(query)     => Right(Command.Request(Some(query)))
            case _ if rest.isEmpty =>
              Left(
                UsageError(s"$RequestName needs a query string, or $Stdin to read it from stdin")
              )
            case _ => Left(UsageError(s"$RequestName takes one query string: quote it"))
        case WhoAmIName =>
          if rest.isEmpty then Right(Command.WhoAmI)
          else Left(UsageError(s"$WhoAmIName takes no parameters"))
        case HelpName     => Right(Command.Help(rest))
        case ExamplesName =>
          rest match
            case Vector(path) => Right(Command.Examples(path))
            case _            =>
              Left(UsageError(s"$ExamplesName takes one module path, such as query+allpages"))
        case CompletionName =>
          rest match
            case Vector(InstallName, name) => shellOf(name).map(Command.CompletionInstall(_))
            case _                         =>
              Left(UsageError(s"$CompletionName $InstallName {${Shell.names.mkString("|")}}"))
        case action if facts.action(action).isDefined || (unknown && !action.contains(ValueMark)) =>
          Right(Command.Action(action, rest.map(Word.of)))
        case word if word.contains(ValueMark) =>
          Left(UsageError(s"the command comes first: $Program {action} name=value..."))
        case word =>
          Left(
            UsageError(s"unknown command $word", Suggest.nearest(word, Commands ++ facts.actions))
          )
    }

  /** The words of the completion callback: `{shell} {index} {words…}`. */
  private def complete(rest: Vector[String]): Either[UsageError, Command] =
    (rest.lift(0), rest.lift(1)) match
      case (Some(name), Some(index)) =>
        for
          shell <- shellOf(name)
          at <- index.toIntOption
            .filter(_ >= 0)
            .toRight(UsageError(s"$CompleteName takes the index of a word, not $index"))
        yield Command.Complete(shell, at, rest.drop(CompleteHead))
      case _ => Left(UsageError(s"$CompleteName {shell} {index} {words...}"))

  private def shellOf(name: String): Either[UsageError, Shell] =
    Shell.of(name).toRight(UsageError(s"unknown shell $name", Suggest.nearest(name, Shell.names)))
