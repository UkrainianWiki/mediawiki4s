package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

import scala.util.control.NonFatal

import sttp.client4.Backend
import sttp.client4.SttpClientException
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.DecodeError
import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.LoginFailed
import ua.org.wikimedia.mediawiki4s.RetriesExhausted
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Explain
import ua.org.wikimedia.mediawiki4s.apidocs.Limits
import ua.org.wikimedia.mediawiki4s.apidocs.Severity
import ua.org.wikimedia.mediawiki4s.apidocs.Snippet
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** Runs a command line: the help and examples, or a request of an action or a replay, sent to the
  * wiki through the library's session, with a write a dry run unless `--confirm`. Every outcome is
  * an [[ExitStatus]], printed text goes through the [[Io]] port only, and nothing of an
  * `Invocation`, a `Command`, a `Word` or a `Built` is printed but through [[Redact]].
  */
object Run:

  private val Program = CommandLine.Program
  private val MaxLagName = Replay.MaxLagName
  private val HomeVariable = "HOME"
  private val HomeProperty = "user.home"

  /** Said after a transport failure of a write that was sent. */
  val UnknownOutcome: String = "the outcome of this write is unknown"

  /** Said after a failure before a confirmed write went out (its token's fetch). */
  val NotSent: String = "the write was not sent"

  /** The prefix of the line a dry run prints instead of sending a write. */
  val DryRunPrefix: String = "dry run, not sent: "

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
    * `stop`, so the first Ctrl-C lets it finish. The answer is printed on stdout as one JSON line.
    */
  def apply(
      invocation: Invocation,
      env: Map[String, String],
      io: Io,
      backend: Backend[Identity],
      facts: Facts,
      stop: StopSignal
  )(using ApiRuntime[Identity]): ExitStatus =
    Notices.routed(io)(dispatch(invocation, env, io, backend, facts, stop))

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
    val outcome: Either[UsageError, ExitStatus] = invocation.command match
      case Command.Action(name, words) if options.help =>
        Help.forLine(name, words, facts, io.width, options.unknown).map(print(io))
      case Command.Help(words) =>
        words.headOption.fold(Right(print(io)(Help.root(facts, io.width)))) { action =>
          Help
            .forLine(action, words.tail.map(Word.of), facts, io.width, options.unknown)
            .map(print(io))
        }
      case _ if options.help      => Right(print(io)(Help.root(facts, io.width)))
      case Command.Examples(path) =>
        Help.examples(path, facts, options.printCode, io.width).map(print(io))
      case Command.Action(name, words) =>
        for
          built <- ParamReader.read(name, words, facts, env, Files.readAllBytes, options.unknown)
          maxLag <- maxLagOf(built.params)
          status <- run.request(
            name,
            built.copy(params = built.params.filterNot((param, _) => param == MaxLagName)),
            maxLag
          )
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
      case Command.WhoAmI               => notYet(io, CommandLine.WhoAmIName)
      case Command.CompletionInstall(_) => notYet(io, CommandLine.CompletionName)
      case Command.Complete(_, _, _)    => notYet(io, CommandLine.CompleteName)
    outcome.fold(usage(io, _), identity)

  /** A usage error on stderr, exit 2. */
  private def usage(io: Io, error: UsageError): ExitStatus =
    io.err(s"$Program: ${error.render}")
    ExitStatus.Usage

  private def print(io: Io)(lines: Vector[String]): ExitStatus =
    lines.foreach(io.out)
    ExitStatus.Ok

  private def notYet(io: Io, command: String): Either[UsageError, ExitStatus] =
    io.err(s"$Program: $command is not available yet")
    Right(ExitStatus.Failed)

  /** The names a replay left out, on one line of stderr. */
  private def leftOut(io: Io, dropped: Vector[String]): Unit =
    if dropped.nonEmpty then io.err(s"left out, set by the library: ${dropped.mkString(", ")}")

  /** The one query string of stdin, blank lines and the spaces around it ignored. */
  private def stdinQuery(io: Io): Either[UsageError, String] =
    io.stdin.map(_.strip).filter(_.nonEmpty).toVector match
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
      if options.printCode then
        Right(print(io)(Snippet.render(request, facts.docs).linesIterator.toVector))
      else if options.check then Right(check(request))
      else
        val credentials = if options.noLogin then None else Credentials.from(env)
        val userAgent = UserAgent.from(env)
        for
          wiki <- options.wiki.toRight(
            UsageError(s"no wiki: give --${Options.Wiki.long} or set ${Options.WikiVariable}")
          )
          aliases <- Aliases.load(env, home)
          endpoint <- Endpoints.resolve(wiki, aliases)
          _ <- refusal(request, credentials, userAgent, endpoint)
        yield
          val dryRun = request.write && !options.confirm
          val base = WikiConfig(
            endpoint,
            userAgent = userAgent,
            dryRun = dryRun,
            onWarning = warning => io.err(s"warning: ${warning.code}: ${warning.text}"),
            onDryRun = sent => io.err(DryRunPrefix + Redact.line(sent, facts, built.secrets))
          )
          val config = maxLag.fold(base)(seconds => base.copy(maxLag = Some(seconds)))
          send(Wiki[Identity](config, backend), request, credentials, request.write && !dryRun)

    /** The findings of the request against the recorded docs, on stderr; exit 1 when the wiki would
      * refuse it.
      */
    private def check(request: ApiRequest): ExitStatus =
      val limits = if options.highLimits then Limits.High else Limits.Low
      val findings = Explain.check(request, facts.docs, limits)
      findings.foreach(finding => io.err(finding.summary))
      if findings.exists(_.severity == Severity.Refused) then ExitStatus.Failed else ExitStatus.Ok

    /** The home folder of the aliases file: `HOME`, else the JVM's; none when neither is set. */
    private def home: Option[Path] =
      env
        .get(HomeVariable)
        .orElse(Option(System.getProperty(HomeProperty)))
        .filter(_.nonEmpty)
        .map(Path.of(_))

    /** Why the request may not go out: a login over plain http to a host that is not loopback (the
      * credentials would cross in clear); for a write, `--confirm` without a login, or a Wikimedia
      * wiki asked without an operator contact.
      */
    private def refusal(
        request: ApiRequest,
        credentials: Option[Credentials],
        userAgent: UserAgent,
        endpoint: Uri
    ): Either[UsageError, Unit] =
      if credentials.isDefined && !Endpoints.secure(endpoint) then
        Left(
          UsageError(
            "a login sends its credentials in clear over http: use https, or --no-login"
          )
        )
      else if !request.write then Right(())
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

    /** Logs in, then sends the request; the answer printed as one row. A confirmed write goes out
      * inside a write window, its token fetched first in a step of its own, so a failure there is
      * known to have sent nothing.
      */
    private def send(
        wiki: Wiki[Identity],
        request: ApiRequest,
        credentials: Option[Credentials],
        writing: Boolean
    ): ExitStatus =
      def answer(note: Option[String]) = guarded(note) {
        val response = wiki.request(request)
        if !response.isDryRun then io.out(ujson.write(response.body))
        ExitStatus.Ok
      }
      val loggedIn = guarded(None) {
        credentials.foreach(c => wiki.session.login(c): Unit)
        ExitStatus.Ok
      }
      if loggedIn != ExitStatus.Ok then loggedIn
      else if !writing then answer(None)
      else
        stop.duringWrites {
          val fetched = guarded(Some(NotSent)) {
            request.token.foreach(tokenType => wiki.session.token(tokenType): Unit)
            ExitStatus.Ok
          }
          if fetched != ExitStatus.Ok then fetched else answer(Some(UnknownOutcome))
        }

    /** `body`'s status, or the status of its failure: an API error or a refused login 1, a
      * transport failure or exhausted retries 3, followed by `note` (what it means for a write).
      */
    private def guarded(note: Option[String])(body: => ExitStatus): ExitStatus =
      try body
      catch
        case e: ApiError =>
          io.err(s"${e.code}: ${e.info}")
          ExitStatus.Failed
        case e: LoginFailed =>
          io.err(e.getMessage)
          ExitStatus.Failed
        case NonFatal(e) if transport(e) =>
          io.err(s"transport: ${describe(e)}")
          note.foreach(io.err)
          ExitStatus.Transport
        case NonFatal(e) =>
          io.err(s"failed: ${name(e)}")
          ExitStatus.Failed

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

  private def name(error: Throwable): String = error.getClass.getSimpleName
