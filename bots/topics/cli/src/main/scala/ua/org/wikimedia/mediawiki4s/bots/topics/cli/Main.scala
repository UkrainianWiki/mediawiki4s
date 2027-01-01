package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.*
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileSystemException, Path}
import java.time.{LocalDate, ZoneOffset}

import scala.util.control.NonFatal

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  StatementAnswers,
  StatementSource,
  StatementsError
}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{PrepareError, Runs}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{ProjectSource, ReplicaProjects}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{RuleFailed, RuleTimeout}
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Shown}
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.replicas.Access
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki, WikiConfig}

/** What `prepare` asks of the network. */
private[cli] trait Network extends AutoCloseable:

  /** The runs of the wikis' dumps. */
  def runs: Runs

  /** Wikidata's statements. */
  def statements: StatementAnswers

  /** Where the projects of other wikis are read from: each is asked when the one before it has not
    * given a project.
    */
  def projects: Vector[ProjectSource]

/** The standard output did not take all that was written: whoever read it has gone, or its disk is
  * full.
  */
private[cli] final case class OutputLost()
    extends RuntimeException("the output was not written whole")

/** The entry point of the topics tool: `status` and `explain` answer on the standard output, `list`
  * writes files, and what a person should know as they run goes to the standard error. Only
  * `prepare` uses the network, and nothing writes to a wiki.
  */
object Main:

  def main(args: Array[String]): Unit =
    val out = utf8(FileOutputStream(FileDescriptor.out))
    val err = utf8(FileOutputStream(FileDescriptor.err))
    val wiring = Wiring(
      sys.env,
      program,
      Path.of("bots", "topics", "rules"),
      () => LocalDate.now(ZoneOffset.UTC),
      DumpSource.fromEnv(_),
      Access.found(_, Path.of(sys.props("user.home"))),
      Live(_, _, _),
      written(out, _),
      line =>
        err.print(line + "\n")
        err.flush()
    )
    sys.exit(run(args.toVector, wiring).code)

  /** A stream to `out` in UTF-8, whatever the machine's encoding is. */
  private[cli] def utf8(out: OutputStream): PrintStream =
    PrintStream(BufferedOutputStream(out), false, UTF_8)

  /** A `PrintStream` keeps a failed write to itself. */
  private def written(out: PrintStream, text: String): Unit =
    out.print(text)
    if out.checkError() then throw OutputLost()

  /** How the tool was started, for the commands it tells a person to run. */
  private def program: String =
    sys.props
      .get("java.class.path")
      .filter(path => path.endsWith(".jar") && !path.contains(File.pathSeparator))
      .fold("topics")(jar => s"java -jar ${Shell.quoted(jar)}")

  /** The dumps of `source`, whose tables are kept in the dumps' own store when it is the site,
    * Wikidata's service, and the replicas when there is an `access` to them.
    */
  private final class Live(userAgent: UserAgent, source: DumpSource, access: Option[Access])
      extends Network:
    private val backend = DefaultSyncBackend()
    private val http = Http(backend, userAgent, wait => Thread.sleep(wait.toMillis))
    val runs: Runs = Runs.of(http, source)
    val statements: StatementAnswers = StatementSource.wikidata(userAgent)
    // What the wiki warns of, a project that it does not know, is told as a project without articles.
    private val api = ProjectSource.api { wiki =>
      val config = WikiConfig.forHost(s"$wiki.org")
      Wiki(config.copy(userAgent = userAgent, onWarning = _ => ()), backend)
    }
    val projects: Vector[ProjectSource] = access.map(ReplicaProjects.over).toVector :+ api
    def close(): Unit = backend.close()

  /** What the tool runs on, so that a spec can run it without the network or the process.
    *
    * @param program
    *   how to start the tool, for the commands it tells a person to run
    * @param rules
    *   the folder that holds a rulebook's folder for each wiki
    * @param today
    *   the day, in UTC
    * @param source
    *   chooses by the environment where the dumps are read from; an `IllegalArgumentException` says
    *   what is wrong with it
    * @param replicas
    *   finds by the environment how the replicas are reached, if they are, or tells what is wrong
    *   with it
    * @param network
    *   opens the network with a User-Agent, the dumps of the source and the replicas
    */
  private[cli] final case class Wiring(
      env: Map[String, String],
      program: String,
      rules: Path,
      today: () => LocalDate,
      source: Map[String, String] => DumpSource,
      replicas: Map[String, String] => Either[String, Option[Access]],
      network: (UserAgent, DumpSource, Option[Access]) => Network,
      stdout: String => Unit,
      tell: String => Unit
  )

  /** Runs the command that `args` ask for and gives its exit status; a failure is told in a line.
    */
  private[cli] def run(args: Vector[String], wiring: Wiring): ExitStatus =
    val shown = wiring.copy(
      stdout = text => wiring.stdout(printed(text)),
      tell = line => wiring.tell(Shown.lines(line))
    )
    ran(args, shown)

  /** `text` fit for a terminal. Its tabs stay: a line for the rulebook has them between its cells.
    */
  private def printed(text: String): String =
    text.split("\t", -1).map(Shown.lines).mkString("\t")

  private def ran(args: Vector[String], wiring: Wiring): ExitStatus =
    CommandLine.parse(args) match
      case Left(stop) =>
        wiring.tell(stop.text)
        if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage
      case Right(invocation) =>
        try
          Commands(wiring).run(invocation)
          ExitStatus.Ok
        catch
          case NonFatal(error)     => failed(error, wiring.tell)
          case _: OutOfMemoryError =>
            wiring.tell("not enough memory: give java more, such as -Xmx4g before -jar")
            ExitStatus.Failed

  private def failed(error: Throwable, tell: String => Unit): ExitStatus =
    def ended(text: String, status: ExitStatus): ExitStatus =
      tell(text)
      status
    error match
      case usage: UsageError  => ended(usage.render, ExitStatus.Usage)
      case e: NotAccepted     => ended(e.getMessage, ExitStatus.Usage)
      case BookErrors(errors) =>
        errors.foreach(error => tell(error.text))
        ExitStatus.Usage
      case e: NotWritten =>
        tell(e.getMessage)
        e.errors.foreach(error => tell(error.text))
        ExitStatus.Usage
      case e: PrepareError                     => ended(e.getMessage, ExitStatus.Usage)
      case e: StatementsError if e.unreachable => ended(e.getMessage, ExitStatus.Transport)
      case e: (DumpError | StatementsError | RuleTimeout | RuleFailed | OutputLost | Undone) =>
        ended(e.getMessage, ExitStatus.Failed)
      case e: FileSystemException if Option(e.getFile).isDefined =>
        ended(
          s"a file could not be read or written: ${e.getFile} (${SafeError.describe(e)})",
          ExitStatus.Failed
        )
      case e: IOException =>
        ended(s"a file could not be read or written: ${SafeError.describe(e)}", ExitStatus.Failed)
      // What a stream of a folder's files wraps.
      case e: UncheckedIOException => failed(e.getCause, tell)
      case other => ended(s"stopped: ${SafeError.describe(other)}", ExitStatus.Transport)

/** A POSIX shell's words. */
private[cli] object Shell:

  private val Plain = """[\p{L}\p{N}_./:@%+,=-]+"""

  /** `word` as a shell reads it back. */
  def quoted(word: String): String =
    if word.matches(Plain) then word else s"'${word.replace("'", "'\\''")}'"
