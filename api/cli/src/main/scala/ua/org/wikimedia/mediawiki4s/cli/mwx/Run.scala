package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.util.control.{ControlThrowable, NonFatal}
import scala.util.{Try, Using}

import sttp.client4.{Backend, SttpClientException}
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiRuntime, ParamValue}
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.cli.*
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** Runs a command line: the help and examples, or a request of an action or a replay, sent to the
  * wiki through the library's session, with a write a dry run unless `--confirm`. Every outcome is
  * an [[ExitStatus]], printed text goes through the [[Io]] port only, and nothing of an
  * `Invocation`, a `Command`, a `Word` or a `Built` is printed but through [[Redact]].
  */
private[mediawiki4s] object Run:

  private val Program = CommandLine.Program
  private val MaxLagName = Replay.MaxLagName
  private val HomeVariable = "HOME"
  private val HomeProperty = "user.home"

  /** How many nonblank lines of stdin are read at most: one query, and one more that refuses it. */
  private val StdinLinesRead = 2

  /** Said after a transport failure of a write that was sent. */
  val UnknownOutcome: String = "the outcome of this write is unknown"

  /** Said after any failure before a confirmed write went out (its token's fetch). */
  val NotSent: String = "the write was not sent"

  /** Said on stderr by `whoami` without credentials, before the anonymous view. */
  val AnonymousView: String = "no credentials: anonymous view"

  /** Said on stderr by `whoami` with credentials and `--no-login`, before the anonymous view. */
  val NoLoginView: String = "not logged in (--no-login): anonymous view"

  /** The prefix of the line a dry run prints instead of sending a write. */
  val DryRunPrefix: String = "dry run, not sent: "

  /** Said on stderr when stdout could not be written (a full disk, a closed pipe): what the run
    * printed there is incomplete, and it exits 1.
    */
  val OutputLost: String =
    s"${CommandLine.Program}: cannot write to stdout: the output is incomplete"

  /** Thrown by a row's emission once stdout has failed: the read ends before its next request. */
  private case object OutputBroken extends ControlThrowable

  /** The line on stderr after the rows of a read: how many there were. */
  def rowCount(n: Int): String = if n == 1 then "1 row" else s"$n rows"

  /** The nonblank lines of stdin as rows, numbered by their line and without the spaces around
    * them: as they are with `whole`, else each a JSON object (a line that is not one kept as a
    * line, which a field refuses).
    */
  private[mwx] def stdinRows(lines: Iterator[String], whole: Boolean): Iterator[Row] =
    lines.zipWithIndex.collect {
      case (line, index) if line.strip.nonEmpty =>
        val number = index + 1
        val text = line.strip
        if whole then Row.Line(text, number)
        else
          Try(ujson.read(text)).toOption
            .collect { case read: ujson.Obj => Row.Json(read, number) }
            .getOrElse(Row.Line(text, number))
    }

  /** Said on stderr when a chain stopped at its bound before its end. */
  val ChainCut: String =
    s"the chain stopped at its bound: --${Options.All.long} reads all of it"

  /** The request of `step` with each hole filled by a value of its parameter's kind. */
  private def sampleOf(step: StepTemplate): ApiRequest =
    step.request(Vector(Filled(step.samples)))

  /** The line on stderr of what a step of a chain did. */
  def stepLine(count: StepCount): String =
    val requests = if count.requests == 1 then "1 request" else s"${count.requests} requests"
    val leftOut = if count.leftOut > 0 then s", ${count.leftOut} left out" else ""
    s"step ${count.step} (${count.action}): $requests, ${rowCount(count.rows)}$leftOut"

  /** Why a row of step `step`'s input gave no value. */
  private def problemLine(step: Int, problem: RowProblem): String = problem match
    case RowProblem.NotJson(n) =>
      s"line $n of stdin is not a JSON object, and a placeholder takes a field of it"
    case RowProblem.NoField(n, path)   => s"step $step: row $n has no field $path"
    case RowProblem.NotAValue(n, path) =>
      s"step $step: the field $path of row $n is an object or an array, not a value"
    case RowProblem.ManyArrays(n, paths) =>
      s"step $step: row $n gives several values in ${paths.mkString(" and ")}; " +
        "a step takes several values from one field only"
    case RowProblem.LeftOut => s"step $step: a row was left out"

  /** The line on stderr of a read that stopped before its end: the token `--resume` takes, in
    * single quotes for a shell (a quote inside written `'\''`).
    */
  def resumeLine(token: ResumeToken): String =
    s"resume: '${token.encode.replace(SingleQuote, QuotedQuote)}'"

  private val SingleQuote = "'"
  private val QuotedQuote = "'\\''"

  /** [[apply]] of the command line `args`, a line it cannot read a usage error. */
  def line(
      args: Seq[String],
      env: Map[String, String],
      io: Io,
      backend: Backend[Identity],
      facts: Facts,
      stop: StopSignal
  )(using ApiRuntime[Identity]): ExitStatus =
    CommandLine.parse(args, env, facts) match
      case Left(error)       => usage(io, error)
      case Right(invocation) => apply(invocation, env, io, backend, facts, stop)

  /** [[apply]] with a stop signal of its own, which no Ctrl-C reaches. */
  def apply(
      invocation: Invocation,
      env: Map[String, String],
      io: Io,
      backend: Backend[Identity],
      facts: Facts
  )(using ApiRuntime[Identity]): ExitStatus =
    apply(invocation, env, io, backend, facts, StopSignal())

  /** Runs the invocation: help, examples, or a request of an action (its words read by
    * [[ParamReader]]) or of a replayed query string ([[Replay]]). A request is printed as code with
    * `--print-code` or checked with `--check` without a wiki; otherwise it needs `--wiki` or
    * `MWX_WIKI`, logs in when credentials are set (unless `--no-login`) and is sent on `backend`. A
    * write is a dry run unless `--confirm`; a confirmed write is sent inside a write window of
    * `stop`, so the first Ctrl-C lets it finish. A read runs in a window too: the first Ctrl-C
    * stops it before its next request, and it ends with 130 after its rows and its resume token.
    * The rows ([[Rows]]) go to stdout in the chosen format ([[Formats]]), their count and a resume
    * token to stderr.
    */
  def apply(
      invocation: Invocation,
      env: Map[String, String],
      io: Io,
      backend: Backend[Identity],
      facts: Facts,
      stop: StopSignal
  )(using ApiRuntime[Identity]): ExitStatus =
    val status = Notices.routed(io)(dispatch(invocation, env, io, backend, facts, stop))
    if io.outFailed then io.err(OutputLost)
    // Output that could not be written fails a run that would have succeeded (exit 1); a run that
    // failed keeps its own status. A lost stderr line counts as stdout's would: the run's count, a
    // resume token or an error may be what was lost.
    if status == ExitStatus.Ok && (io.outFailed || io.errFailed) then ExitStatus.Failed else status

  private def dispatch(
      invocation: Invocation,
      env: Map[String, String],
      io: Io,
      backend: Backend[Identity],
      facts: Facts,
      stop: StopSignal
  )(using ApiRuntime[Identity]): ExitStatus =
    val options = invocation.options
    val run = Running(options, env, io, backend, facts, stop)
    if !options.version then nearLacking(invocation.command, options.unknown, io, facts)
    val outcome: Either[UsageError, ExitStatus] = invocation.command match
      case _ if options.version => Right(print(io)(Vector(Version.line(Version.current))))
      case Command.Action(name, words) if options.help =>
        Help.forLine(name, words, facts, io.width, options.unknown).map(print(io))
      case Command.Chain(Command.Action(name, words), _) if options.help =>
        Help.forLine(name, words, facts, io.width, options.unknown).map(print(io))
      case Command.Help(words) =>
        words.headOption.fold(Right(print(io)(Help.root(facts, io.width)))) { first =>
          // A command's own help, unless it shadows an action and words follow (`help help
          // modules=main`): those are the action's.
          Help
            .forCommand(first, facts, io.width)
            .filter(_ => words.tail.isEmpty || facts.action(first).isEmpty)
            .map(lines => Right(print(io)(lines)))
            .getOrElse(
              Help
                .forLine(first, words.tail.map(Word.of), facts, io.width, options.unknown)
                .map(print(io))
            )
        }
      case _ if options.help      => Right(print(io)(Help.root(facts, io.width)))
      case Command.Examples(path) =>
        Help.examples(path, facts, options.printCode, io.width).map(print(io))
      case Command.Action(name, words) =>
        for
          step <- StepTemplate.of(name, words, facts, env, options.unknown)
          built = step.built
          maxLag <- maxLagOf(built.params)
          status <-
            if step.holes.nonEmpty then run.chain(Vector(step), maxLag)
            else
              run.request(
                name,
                built.copy(params = built.params.filterNot((param, _) => param == MaxLagName)),
                maxLag
              )
        yield status
      case Command.Chain(first, rest) =>
        for
          steps <- (first +: rest).zipWithIndex.foldLeft[Either[UsageError, Vector[StepTemplate]]](
            Right(Vector.empty)
          ) { case (sofar, (Command.Action(name, words), index)) =>
            for
              done <- sofar
              source = done.lastOption.map { before =>
                val sample = sampleOf(before)
                RowSource.of(sample, Rows.mode(sample, options.raw), facts)
              }
              step <- StepTemplate.of(name, words, facts, env, options.unknown, source)
              _ <- laterRefusal(step, index)
            yield done :+ step
          }
          maxLag <- steps.foldLeft[Either[UsageError, Option[Int]]](Right(None)) { (sofar, step) =>
            sofar.flatMap(found => maxLagOf(step.built.params).map(found.orElse(_)))
          }
          status <- run.chain(steps, maxLag)
        yield status
      case Command.Request(query) =>
        for
          text <- query.fold(stdinQuery(io))(Right(_))
          replayed <- Replay.read(text, facts, env)
          maxLag <- replayed.maxLag.fold(Right(None))(seconds =>
            wholeSeconds(seconds.toString).map(Some(_))
          )
          _ = leftOut(io, replayed.dropped)
          status <- run.request(
            replayed.action,
            Built(replayed.params, Vector.empty, Vector.empty, replayed.secrets),
            maxLag
          )
        yield status
      case Command.WhoAmI                    => run.whoami()
      case Command.CompletionInstall(shell)  => install(shell, env, homeOf(env), io)
      case Command.Complete(_, index, words) =>
        complete(index, words, env, io, facts)
        Right(ExitStatus.Ok)
    outcome.fold(usage(io, _), identity)

  /** Under `--unknown`, an action the docs lack that is near a command or an action they know (a
    * typo, most likely): said on stderr with the nearest names before it runs, still a dry run
    * unless `--confirm`, or before its help.
    */
  private def nearLacking(command: Command, unknown: Boolean, io: Io, facts: Facts): Unit =
    val named = command match
      case Command.Action(name, _)        => Some(name)
      case Command.Help(words) if unknown =>
        words.headOption.filterNot(CommandLine.Commands.contains)
      case _ => None
    named.filter(facts.action(_).isEmpty).foreach { name =>
      val nearest = Suggest.nearest(name, CommandLine.Commands ++ facts.actions)
      if nearest.nonEmpty then
        io.err(s"$name: an action the docs lack; nearest: ${nearest.mkString(", ")}")
    }

  /** Why step `index` (from 0) of a chain cannot follow the one before it: a later step takes the
    * fields of that step's rows, so it needs a placeholder, and not `{}`, which takes stdin's
    * lines.
    */
  private def laterRefusal(step: StepTemplate, index: Int): Either[UsageError, Unit] =
    val number = index + 1
    if index == 0 then Right(())
    else if step.holes.isEmpty then
      Left(
        UsageError(
          s"step $number takes nothing from step $index: put a {field} of its rows in a value"
        )
      )
    else if step.wholeLines then
      Left(
        UsageError(s"{} takes stdin's lines; step $number takes a {field} of step $index's rows")
      )
    else Right(())

  /** A usage error on stderr, exit 2. */
  private def usage(io: Io, error: UsageError): ExitStatus =
    io.err(s"$Program: ${error.render}")
    ExitStatus.Usage

  private def print(io: Io)(lines: Vector[String]): ExitStatus =
    lines.foreach(io.out)
    ExitStatus.Ok

  /** The candidates of the shell's callback, one per line on stdout and nothing else: a failure
    * (the aliases file unreadable, a word the docs cannot lay out) gives no candidates, and nothing
    * reaches the network.
    */
  private def complete(
      index: Int,
      line: Vector[String],
      env: Map[String, String],
      io: Io,
      facts: Facts
  ): Unit =
    val (typed, current) = Completion.words(line, index)
    val aliases = Aliases.load(env, homeOf(env)).getOrElse(Map.empty)
    Try(Complete.candidates(typed, current, facts, aliases)).getOrElse(Vector.empty).foreach(io.out)

  /** Writes the shell's stub to its folder under the home folder (made when missing), the path on
    * stdout and, for zsh, what the user adds to `fpath` on stderr.
    */
  private[mwx] def install(
      shell: Shell,
      env: Map[String, String],
      homeFolder: Option[Path],
      io: Io
  ): Either[UsageError, ExitStatus] =
    for
      home <- homeFolder.toRight(UsageError("no home folder: set HOME"))
      file = Completion.installPath(shell, env, home).resolve(Completion.fileName(shell, Program))
      _ <- Try {
        Files.createDirectories(file.getParent)
        Files.writeString(file, Completion.stub(shell, Program), StandardCharsets.UTF_8)
      }.toEither.left.map(e => UsageError(s"cannot write $file: ${e.getClass.getSimpleName}"))
    yield
      io.out(file.toString)
      if shell == Shell.Zsh then io.err(s"add ${file.getParent} to fpath before compinit")
      ExitStatus.Ok

  /** The home folder: `HOME`, else the JVM's; none when neither is set. */
  private def homeOf(env: Map[String, String]): Option[Path] =
    env
      .get(HomeVariable)
      .orElse(Option(System.getProperty(HomeProperty)))
      .filter(_.nonEmpty)
      .map(Path.of(_))

  /** The names a replay left out, on one line of stderr. */
  private def leftOut(io: Io, dropped: Vector[String]): Unit =
    if dropped.nonEmpty then io.err(s"left out, set by the library: ${dropped.mkString(", ")}")

  /** The one query string of stdin, blank lines and the spaces around it ignored. Reading stops at
    * a second nonblank line, which is refused at once (an open pipe need not end first); one line
    * waits for the end of stdin, which shows that it is the only one.
    */
  private def stdinQuery(io: Io): Either[UsageError, String] =
    io.stdin.map(_.strip).filter(_.nonEmpty).take(StdinLinesRead).toVector match
      case Vector(query) => Right(query)
      case Vector()      => Left(UsageError("no query string on stdin"))
      case _ => Left(UsageError("stdin holds more than one line: give one query string"))

  /** The `maxlag` of the words, which configures the wiki instead of going out as a parameter. */
  private def maxLagOf(params: Vector[(String, ParamValue)]): Either[UsageError, Option[Int]] =
    params.collectFirst { case (MaxLagName, value) => Replay.wire(value) } match
      case None       => Right(None)
      case Some(text) => wholeSeconds(text).map(Some(_))

  private def wholeSeconds(text: String): Either[UsageError, Int] =
    text.toIntOption
      .filter(_ >= 0)
      .toRight(UsageError(s"$MaxLagName takes a whole number of seconds"))

  /** What a request needs beside itself. */
  private final class Running(
      options: Options,
      env: Map[String, String],
      io: Io,
      backend: Backend[Identity],
      facts: Facts,
      stop: StopSignal
  )(using ApiRuntime[Identity]):

    /** The request of `action`: printed as code, checked, or sent; a usage error before anything is
      * sent.
      */
    def request(action: String, built: Built, maxLag: Option[Int]): Either[UsageError, ExitStatus] =
      val request = Requests.build(action, built, facts)
      options.printCode match
        case Some(options) =>
          // Why the code is raw goes to stderr first, as a comment: stdout holds only the code.
          val written = Help.code(request, facts, options)
          written.note.foreach(io.err)
          Right(print(io)(written.text.linesIterator.toVector))
        case None => sendOrCheck(request, built, maxLag)

    /** The request checked with `--check`, or sent. */
    private def sendOrCheck(
        request: ApiRequest,
        built: Built,
        maxLag: Option[Int]
    ): Either[UsageError, ExitStatus] =
      if options.check then Right(check(request))
      else
        // A write without --confirm is not sent; the dry run and the http refusal share this value.
        val dryRun = request.write && !options.confirm
        for
          name <- wikiName
          asked <- pagingOf(request)
          endpoint <- endpointOf(name)
          _ <- loginRefusal(endpoint)
          _ <- secretRefusal(request, built.secrets, endpoint, sent = !dryRun)
          _ <- writeRefusal(request, endpoint)
        yield
          val config = configOf(endpoint, dryRun, built.secrets, maxLag)
          val secrets = Redact.secretsOf(request, facts, built.secrets).toSet
          val readAs: Option[String] => ResumeToken.Read =
            ResumeToken.Read(request, Rows.mode(request, options.raw), secrets, endpoint, _)
          send(Wiki[Identity](config, traced), request, dryRun, asked, readAs)

    /** A chain of reads ([[Chain]]), its first step fed by stdin when it has holes: refused with
      * `--resume` and `--print-code`, with a step that writes, and with holes in its first step
      * while stdin is a terminal; with `--check` each step is checked with its holes filled by a
      * value of its parameter's kind, and stdin is not read.
      */
    def chain(steps: Vector[StepTemplate], maxLag: Option[Int]): Either[UsageError, ExitStatus] =
      val plain = steps.map(step =>
        step.copy(built =
          step.built.copy(params = step.built.params.filterNot((name, _) => name == MaxLagName))
        )
      )
      val samples = plain.map(sampleOf)
      val first = plain.head
      val writing = plain.zip(samples).collectFirst { case (step, sample) if sample.write => step }
      if options.resume.isDefined then
        Left(UsageError(s"--${Options.Resume.long} continues a single read, not a chain"))
      else if options.printCode.isDefined then
        Left(UsageError(s"--${Options.PrintCode.long} writes a single request, not a chain"))
      else
        writing match
          case Some(step) =>
            val held = step.holes.headOption.flatMap(hole =>
              step.built.params.collectFirst { case (hole.param, value) =>
                s"${hole.param}=${Replay.wire(value)}"
              }
            )
            Left(
              UsageError(
                s"${step.action} writes; a chain only reads: ${held.getOrElse("a value")} " +
                  "holds a placeholder; write \\{ for a brace sent as written"
              )
            )
          case None if options.check =>
            val statuses = samples.map(check)
            Right(statuses.find(_ != ExitStatus.Ok).getOrElse(ExitStatus.Ok))
          case None if first.holes.nonEmpty && io.stdinTerminal =>
            Left(
              UsageError(
                s"the placeholders of ${first.action} read stdin, which is a terminal: " +
                  "pipe the values in"
              )
            )
          case None =>
            val secrets = plain.flatMap(_.built.secrets).toSet
            for
              name <- wikiName
              endpoint <- endpointOf(name)
              _ <- loginRefusal(endpoint)
              _ <- samples.foldLeft[Either[UsageError, Unit]](Right(())) { (sofar, sample) =>
                sofar.flatMap(_ => secretRefusal(sample, secrets, endpoint, sent = true))
              }
            yield
              val config = configOf(endpoint, dryRun = false, secrets, maxLag)
              chained(Wiki[Identity](config, traced), plain, samples, endpoint, secrets)

    /** Logs in, then runs the chain in a read's window: the last step's rows on stdout, each step's
      * count, the rows' count and how it ended on stderr.
      */
    private def chained(
        wiki: Wiki[Identity],
        steps: Vector[StepTemplate],
        samples: Vector[ApiRequest],
        endpoint: Uri,
        secrets: Set[String]
    ): ExitStatus =
      attempt(None, Diagnose.hint)(credentials.map(wiki.session.login)) match
        case Left(status) => status
        case Right(user)  =>
          val limits = Diagnose.limits(options.highLimits, user)
          if options.explain then
            samples.foreach(sample => Diagnose.before(sample, facts, limits).foreach(io.err))
          val readAs: ApiRequest => ResumeToken.Read = request =>
            ResumeToken.Read(
              request,
              Rows.mode(request, options.raw),
              Redact.secretsOf(request, facts, secrets).toSet,
              endpoint,
              user.map(_.user.wire)
            )
          val extent =
            options.rows.fold(if options.all then Extent.All else Extent.FirstAnswer)(
              Extent.Rows(_)
            )
          val sink = Formats.Sink(Formats.chosen(options.output, io), io)
          // Stdin is read on a thread of its own, so a stop ends a chain that waits on it.
          val feed = StdinFeed(io.stdin, () => stop.requested)
          val input =
            Option.when(steps.head.holes.nonEmpty)(stdinRows(feed, steps.head.wholeLines))
          // The rows a format holds are written inside the window too.
          val (result, count) = Using.resource(feed)(_ =>
            stop.duringWrites {
              val ran = Chain.run(
                wiki,
                steps,
                input,
                extent,
                stop,
                readAs,
                sink.emit,
                () => io.outFailed,
                options.raw
              )
              ran -> sink.finish()
            }
          )
          result.counts.foreach(counted => io.err(stepLine(counted)))
          io.err(rowCount(count))
          result.end match
            case _ if stop.stoppedWith.isDefined => stopped(stop)
            case ChainEnd.Complete               => ExitStatus.Ok
            case ChainEnd.OutputLost             => ExitStatus.Ok
            case ChainEnd.Stopped                => stopped(stop)
            case ChainEnd.Cut                    =>
              io.err(ChainCut)
              ExitStatus.Ok
            case ChainEnd.Failed(step, error, sent) =>
              val status = failure(error, None, Diagnose.after(_, sent, facts, limits))
              io.err(
                s"in step $step (${steps(step - 1).action}): ${Redact.line(sent, facts, secrets)}"
              )
              status
            case ChainEnd.BadRow(step, problem) =>
              io.err(problemLine(step, problem))
              ExitStatus.Failed

    /** `whoami`: logs in when credentials are set (else says so on stderr) and prints the account
      * the session is ([[WhoAmI]]) on stdout. It always asks a wiki, so `--check` and
      * `--print-code`, which promise not to, are refused.
      */
    def whoami(): Either[UsageError, ExitStatus] =
      for
        _ <- Either.cond(
          !options.check && options.printCode.isEmpty,
          (),
          UsageError(
            s"${CommandLine.WhoAmIName} does not take --${Options.Check.long} or " +
              s"--${Options.PrintCode.long}"
          )
        )
        name <- wikiName
        endpoint <- endpointOf(name)
        _ <- loginRefusal(endpoint)
      yield
        val wiki = Wiki[Identity](
          configOf(endpoint, dryRun = false, secrets = Set.empty, maxLag = None),
          traced
        )
        if credentials.isEmpty then
          io.err(if options.noLogin && Credentials.from(env).isDefined then NoLoginView
          else AnonymousView)
        guarded(None, Diagnose.hint) {
          credentials.foreach(c => wiki.session.login(c): Unit)
          WhoAmI.lines(wiki.session.userInfo, io.width).foreach(io.out)
          ExitStatus.Ok
        }

    /** The credentials of the environment, none with `--no-login`. */
    private lazy val credentials: Option[Credentials] =
      if options.noLogin then None else Credentials.from(env)

    private lazy val userAgent: UserAgent = UserAgent.from(env)

    /** The wiki of `--wiki` or `MWX_WIKI`. */
    private def wikiName: Either[UsageError, String] =
      options.wiki.toRight(
        UsageError(s"no wiki: give --${Options.Wiki.long} or set ${Options.WikiVariable}")
      )

    /** The endpoint of a wiki's name: a host, an address or an alias of the aliases file. */
    private def endpointOf(name: String): Either[UsageError, Uri] =
      for
        aliases <- Aliases.load(env, home)
        endpoint <- Endpoints.resolve(name, aliases)
      yield endpoint

    /** The wiki's configuration: warnings on stderr, a write not sent under `dryRun` shown on
      * stderr with `secrets` and the docs' sensitive values redacted.
      */
    private def configOf(
        endpoint: Uri,
        dryRun: Boolean,
        secrets: Set[String],
        maxLag: Option[Int]
    ): WikiConfig =
      val base = WikiConfig(
        endpoint,
        userAgent = userAgent,
        dryRun = dryRun,
        onWarning = warning => io.err(s"warning: ${warning.code}: ${warning.text}"),
        onDryRun = sent => io.err(DryRunPrefix + Redact.line(sent, facts, secrets))
      )
      maxLag.fold(base)(seconds => base.copy(maxLag = Some(seconds)))

    /** The backend, wrapped in a [[TraceBackend]] writing to stderr with `--trace`, timed by the
      * runtime's clock, and with `--cache` in an [[AnswerCache]] over that, so that an answer kept
      * is not traced as sent.
      */
    private def traced: Backend[Identity] =
      val seen =
        if options.trace == TraceLevel.Off then backend
        else
          val runtime = summon[ApiRuntime[Identity]]
          TraceBackend(backend, options.trace, facts, io.err, () => runtime.monotonic.toMillis)
      options.cache
        .zip(options.cacheAge)
        .fold(seen)((folder, age) => AnswerCache(folder, age).over(seen))

    /** The findings of the request against the recorded docs ([[Diagnose.before]]), on stderr, with
      * the high limits only with `--high-limits` (nothing logs in); exit 1 when the wiki would
      * refuse it.
      */
    private def check(request: ApiRequest): ExitStatus =
      val findings = Diagnose.findings(request, facts, Diagnose.limits(options.highLimits, None))
      findings.foreach(finding => io.err(finding.summary))
      if Diagnose.refused(findings) then ExitStatus.Failed else ExitStatus.Ok

    /** The token of `--resume`, decoded. A write is never paged: it reads one answer, so
      * `--resume`, `--rows` and `--all` are refused with it (a continued write would be another
      * write).
      */
    private def pagingOf(request: ApiRequest): Either[UsageError, Option[ResumeToken]] =
      val paging = Vector(
        Options.Resume -> options.resume.isDefined,
        Options.Rows -> options.rows.isDefined,
        Options.All -> options.all
      ).collectFirst { case (option, true) => option }
      paging.filter(_ => request.write) match
        case Some(option) =>
          Left(UsageError(s"--${option.long} pages a read; a write sends one request"))
        case None => options.resume.fold(Right(None))(ResumeToken.decode(_).map(Some(_)))

    /** `token`, refused unless `read` printed it: another read (other words, another wiki or
      * another account) would skip rows of its own. Checked once the login has said who the read
      * runs as, before the read is sent.
      */
    private def owned(token: ResumeToken, read: ResumeToken.Read): Either[UsageError, ResumeToken] =
      Either.cond(read.owns(token), token, ResumeToken.OtherRead)

    /** The home folder of the aliases file: `HOME`, else the JVM's; none when neither is set. */
    private def home: Option[Path] = homeOf(env)

    /** Why a login may not go out: over plain http to a host that is not loopback, the credentials
      * would cross in clear ([[secretRefusal]] is the same rule for a request's own secrets).
      */
    private def loginRefusal(endpoint: Uri): Either[UsageError, Unit] =
      if credentials.isDefined && !Endpoints.secure(endpoint) then
        Left(
          UsageError(
            "a login sends its credentials in clear over http: use https, or --no-login"
          )
        )
      else Right(())

    /** Why a request may not go out: it carries a secret (a name `ApiRequest.isSecret` holds, one
      * the docs mark sensitive, or one of `secrets`, read from the environment), which over plain
      * http to a host that is not loopback would cross in clear; the message names the parameters,
      * never their values. Only a request that is `sent` is refused: a dry-run write (a write
      * without `--confirm`, the `dryRun` of [[request]]) sends nothing, and its line shows the
      * secret as `<redacted>`.
      */
    private def secretRefusal(
        request: ApiRequest,
        secrets: Set[String],
        endpoint: Uri,
        sent: Boolean
    ): Either[UsageError, Unit] =
      lazy val carried = Redact.secretsOf(request, facts, secrets)
      if sent && !Endpoints.secure(endpoint) && carried.nonEmpty then
        Left(
          UsageError(
            s"a request with a secret (${carried.mkString(", ")}) sends it in clear over http: " +
              "use https"
          )
        )
      else Right(())

    /** Why a write may not go out: `--confirm` without a login, or a Wikimedia wiki asked without
      * an operator contact.
      */
    private def writeRefusal(request: ApiRequest, endpoint: Uri): Either[UsageError, Unit] =
      if !request.write then Right(())
      else if options.confirm && options.noLogin then
        Left(UsageError(s"--${Options.Confirm.long} sends a write logged in: leave out --no-login"))
      else if options.confirm && credentials.isEmpty then
        Left(
          UsageError(
            s"--${Options.Confirm.long} needs credentials: set " +
              s"${Credentials.BotUserVariable} and ${Credentials.BotPasswordVariable}, " +
              s"${Credentials.OAuth2TokenVariable}, or ${Credentials.AccountUserVariable} and " +
              Credentials.AccountPasswordVariable
          )
        )
      else if endpoint.host.exists(WikiConfig.isWikimediaHost) && !userAgent.hasContact then
        Left(
          UsageError(
            "a write to a Wikimedia wiki needs an operator contact: " +
              "set MEDIAWIKI4S_USER_AGENT with one"
          )
        )
      else Right(())

    /** Logs in, then, with `--explain`, prints the findings of the request ([[Diagnose.before]],
      * with the high limits of `--high-limits` or of an account that has them), then sends it: a
      * dry-run write to the dry-run hook, anything else read as rows. A confirmed write goes out
      * inside a write window, its token fetched first in a step of its own, so a failure there is
      * known to have sent nothing; a read runs in a window of its own, which a Ctrl-C stops between
      * two requests. An API error of the request is explained by [[Diagnose.after]], one of the
      * login or the token's fetch by its hint only.
      */
    private def send(
        wiki: Wiki[Identity],
        request: ApiRequest,
        dryRun: Boolean,
        asked: Option[ResumeToken],
        readAs: Option[String] => ResumeToken.Read
    ): ExitStatus =
      val loggedIn = for
        user <- attempt(None, Diagnose.hint)(credentials.map(wiki.session.login))
        read = readAs(user.map(_.user.wire))
        // The account is the one the wiki reported: checked after the login, before the read.
        resume <- asked.fold(Right(None))(owned(_, read).map(Some(_))).left.map(usage(io, _))
      yield (user, read, resume)
      loggedIn match
        case Left(status)                => status
        case Right((user, read, resume)) =>
          val limits = Diagnose.limits(options.highLimits, user)
          // A later page's error is explained against this first request: its continuation keys,
          // which the recorded parameters do not check, make no difference to the findings.
          val explained: ApiError => Vector[String] = Diagnose.after(_, request, facts, limits)
          if options.explain then Diagnose.before(request, facts, limits).foreach(io.err)
          if request.write && dryRun then
            guarded(None, explained) {
              wiki.request(request): Unit
              ExitStatus.Ok
            }
          else if !request.write then
            stop.duringWrites(rows(wiki, request, resume, read, stop, None, explained))
          else
            stop.duringWrites {
              val fetched = guarded(None, Diagnose.hint) {
                request.token.foreach(tokenType => wiki.session.token(tokenType): Unit)
                ExitStatus.Ok
              }
              // Any failure of the fetch, an API error as much as a transport one, left the write
              // unsent. The write is one request, which a Ctrl-C lets finish: it reads a signal of
              // its own; only a transport failure of it leaves its outcome unknown.
              if fetched != ExitStatus.Ok then
                io.err(NotSent)
                fetched
              else rows(wiki, request, None, read, StopSignal(), Some(UnknownOutcome), explained)
            }

    /** The rows of the request on stdout, their count on stderr, then the resume token of a read
      * that did not reach its end, unless stdout failed (during the read or at its finish): the
      * run's status that of its failure (`note` said after a transport failure, an API error
      * explained by `explained`), that of the signal when `signal` stopped it (also during the
      * read's last answer, which leaves no token to print), else 0. A write reads its one answer
      * and prints neither a count nor a token; a read prints no token that would start it over.
      */
    private def rows(
        wiki: Wiki[Identity],
        request: ApiRequest,
        resume: Option[ResumeToken],
        read: ResumeToken.Read,
        signal: StopSignal,
        note: Option[String],
        explained: ApiError => Vector[String]
    ): ExitStatus =
      val extent =
        if request.write then Extent.FirstAnswer
        else
          options.rows.fold(if options.all then Extent.All else Extent.FirstAnswer)(Extent.Rows(_))
      val sink = Formats.Sink(Formats.chosen(options.output, io), io)
      val mode = Rows.mode(request, options.raw)
      // Once stdout fails (a closed pipe) the read ends at once: its rows would be lost, and a
      // resume token would skip them.
      val emit: ujson.Value => Unit = row =>
        sink.emit(row)
        if io.outFailed then throw OutputBroken
      val outcome =
        try Rows.read(wiki, request, mode, extent, resume, read, signal, emit)
        catch case OutputBroken => Right(None)
      val count = sink.finish()
      // A write's answer is its one response: its count says nothing.
      if !request.write then io.err(rowCount(count))
      // A token of the read's very start (a first request that failed) would only run it again.
      // Nor is a token told once stdout has failed, also in `finish` (the rows a JSON array or a
      // short table held until the end): it would skip rows that never reached stdout. The run's
      // status stays the outcome's; `apply` fails a run that would have succeeded.
      def told(token: ResumeToken): Unit =
        if !request.write && !io.outFailed && !token.atStart then io.err(resumeLine(token))
      outcome match
        // A signal during the last answer: the read is complete (no token), yet it was stopped.
        case Right(None) =>
          if !request.write && signal.requested then stopped(signal) else ExitStatus.Ok
        case Right(Some(token)) =>
          told(token)
          if signal.requested then stopped(signal) else ExitStatus.Ok
        case Left((error, token)) =>
          val status = failure(error, note, explained)
          told(token)
          status

    /** The status of a run `signal` stopped: that of the signal whose press stopped it (130 for
      * SIGINT, 143 for SIGTERM), 130 when none is recorded.
      */
    private def stopped(signal: StopSignal): ExitStatus =
      signal.stoppedWith.getOrElse(ExitStatus.Interrupted)

    /** `body`'s status, or the status of its failure: an API error (followed by the lines
      * `explained` gives for it) or a refused login 1, a transport failure or exhausted retries 3,
      * followed by `note` (what it means for a write).
      */
    private def guarded(note: Option[String], explained: ApiError => Vector[String])(
        body: => ExitStatus
    ): ExitStatus =
      attempt(note, explained)(body).merge

    /** `body`'s value, or the status of its failure; see [[guarded]]. */
    private def attempt[A](note: Option[String], explained: ApiError => Vector[String])(
        body: => A
    ): Either[ExitStatus, A] =
      try Right(body)
      catch case NonFatal(e) => Left(failure(e, note, explained))

    /** The status of `error`, said on stderr; see [[guarded]]. */
    private def failure(
        error: Throwable,
        note: Option[String],
        explained: ApiError => Vector[String]
    ): ExitStatus = error match
      case e: ApiError =>
        io.err(s"${e.code}: ${e.info}")
        explained(e).foreach(io.err)
        ExitStatus.Failed
      case e: LoginFailed =>
        io.err(e.getMessage)
        ExitStatus.Failed
      case e if transport(e) =>
        io.err(s"transport: ${describe(e)}")
        retried(e).foreach(io.err)
        note.foreach(io.err)
        ExitStatus.Transport
      case e =>
        io.err(s"failed: ${name(e)}")
        ExitStatus.Failed

  /** The hint of a refusal the library retried until it gave up (`maxlag`, `ratelimited`,
    * `readonly`), which ends as `RetriesExhausted`, not as the `ApiError`.
    */
  private def retried(error: Throwable): Vector[String] = error match
    case RetriesExhausted(_, last: ApiError) => Diagnose.hint(last)
    case _                                   => Vector.empty

  private def transport(error: Throwable): Boolean = error match
    case _: RetriesExhausted | _: HttpError | _: DecodeError | _: SttpClientException |
        _: IOException =>
      true
    case _ => false

  /** A failure as its class and a message that holds no request: an sttp exception's text names the
    * request's address (a query included), so its cause is shown instead, and a decode error's text
    * may quote the answer.
    */
  private def describe(error: Throwable): String = error match
    case e: RetriesExhausted    => s"${name(e)}: ${e.getMessage}; the last: ${describe(e.last)}"
    case e: DecodeError         => s"${name(e)}: the answer could not be read"
    case e: SttpClientException => Option(e.cause).fold(name(e))(c => s"${name(e)}: ${describe(c)}")
    case e                      => Option(e.getMessage).fold(name(e))(m => s"${name(e)}: $m")

  private def name(error: Throwable): String = Redact.className(error)
