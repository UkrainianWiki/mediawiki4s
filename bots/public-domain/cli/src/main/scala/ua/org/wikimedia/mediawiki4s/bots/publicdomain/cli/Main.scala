package ua.org.wikimedia.mediawiki4s.bots.publicdomain.cli

import java.io.*
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileSystemException, Files, Path}
import java.time.Instant

import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.publicdomain.*
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, SafeError, Shown, Site, Sites}
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, Http}
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsApi
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** The standard output did not take all that was written: whoever read it has gone, or its disk is
  * full.
  */
private[cli] final case class OutputLost()
    extends RuntimeException("the output was not written whole")

/** The entry point of the public domain lists bot: `prepare` reads the sources and keeps what it
  * read, `list` writes the files from that without the network. What was made is told on the
  * standard output, the steps and the failures on the standard error. Nothing writes to a wiki.
  */
object Main:

  private val NoContact = "set MEDIAWIKI4S_USER_AGENT with an operator contact"
  private val CacheVariable = "XDG_CACHE_HOME"
  private val HomeCache = ".cache"

  /** The language of the list and the press sheet. */
  private val Language = "uk"

  def main(args: Array[String]): Unit =
    val out = utf8(FileOutputStream(FileDescriptor.out))
    val err = utf8(FileOutputStream(FileDescriptor.err))
    val tell: String => Unit = line =>
      err.print(line + "\n")
      err.flush()
    val wiring = Wiring(
      sys.env,
      program,
      () => Instant.now(),
      Live(_, tell),
      written(out, _),
      tell
    )
    sys.exit(run(args.toVector, wiring).code)

  /** A stream to `out` in UTF-8, whatever the machine's encoding is. */
  private def utf8(out: OutputStream): PrintStream =
    PrintStream(BufferedOutputStream(out), false, UTF_8)

  /** A `PrintStream` keeps a failed write to itself. */
  private def written(out: PrintStream, text: String): Unit =
    out.print(text)
    if out.checkError() then throw OutputLost()

  /** How the tool was started, for the command it tells a person to run. */
  private def program: String =
    sys.props
      .get("java.class.path")
      .filter(path => path.endsWith(".jar") && !path.contains(File.pathSeparator))
      .fold("public-domain")(jar => s"java -jar $jar")

  /** The wikis and the page views on the network, read anonymously. */
  private final class Live(userAgent: UserAgent, tell: String => Unit) extends Wikis:
    private val backend: Backend[Identity] = DefaultSyncBackend()
    private def reading(id: String): Wiki[Identity] =
      Sites.anonymous(BotConfig.forSite(Site.wikimediaWiki(id), userAgent, tell), backend)
    val wikipedia: Wiki[Identity] = reading("uk.wikipedia")
    val wikisource: Wiki[Identity] = reading("uk.wikisource")
    val wikidata: Wiki[Identity] = reading("www.wikidata")
    val commons: Wiki[Identity] = reading("commons.wikimedia")
    val views: PageviewsApi =
      PageviewsApi(Http(backend, userAgent, wait => Thread.sleep(wait.toMillis)))

  /** What the bot runs on, so that a spec can run it without the network or the process.
    *
    * @param program
    *   how to start the bot, for the command it tells a person to run
    * @param clock
    *   the time, which a kept run states
    * @param network
    *   opens the wikis and the page views with a User-Agent
    */
  private[cli] final case class Wiring(
      env: Map[String, String],
      program: String,
      clock: () => Instant,
      network: UserAgent => Wikis,
      stdout: String => Unit,
      tell: String => Unit
  )

  /** Runs the command that `args` ask for and gives its exit status; a failure is told in a line.
    */
  private[cli] def run(args: Vector[String], wiring: Wiring): ExitStatus =
    val shown = wiring.copy(
      stdout = text => wiring.stdout(Shown.lines(text)),
      tell = line => wiring.tell(Shown.lines(line))
    )
    CommandLine.parse(args) match
      case Left(stop) =>
        shown.tell(stop.text)
        if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage
      case Right(invocation) =>
        try
          invocation match
            case asked: Invocation.Prepare => prepare(asked, shown)
            case asked: Invocation.ListOf  => list(asked, shown)
        catch case NonFatal(error) => failed(error, shown.tell)

  private def prepare(asked: Invocation.Prepare, wiring: Wiring): ExitStatus =
    val userAgent = UserAgent.from(wiring.env)
    if !userAgent.hasContact then throw UsageError(NoContact)
    decisions(asked.decisions, wiring.tell) match
      case None        => ExitStatus.Usage
      case Some(lines) =>
        // Before the network, so that a wrong folder costs no reading.
        val dump = asked.wikidata.map(folder => ItemLinks.open(existing(folder)))
        val prepared = Prepare.run(
          wiring.network(userAgent),
          dump,
          asked.year,
          lines.map(_.decision),
          wiring.clock,
          wiring.tell
        )
        val file = Prepared.file(cache(wiring.env), asked.year)
        Prepared.save(prepared, file)
        wiring.stdout(s"kept in ${file.toString}\n")
        ExitStatus.Ok

  private def existing(folder: Path): Path =
    if !Files.isDirectory(folder) then throw UsageError(s"no such folder: ${folder.toString}")
    folder

  private def list(asked: Invocation.ListOf, wiring: Wiring): ExitStatus =
    decisions(asked.decisions, wiring.tell) match
      case None        => ExitStatus.Usage
      case Some(lines) =>
        Prepared.load(Prepared.file(cache(wiring.env), asked.year), asked.year) match
          case Left(reason) =>
            val year = asked.year.toString
            wiring.tell(
              s"$reason; run prepare --year $year first: ${wiring.program} prepare --year $year"
            )
            ExitStatus.Usage
          case Right(prepared) =>
            val errors = unknown(lines, prepared)
            if errors.isEmpty then
              write(asked, prepared, lines.map(_.decision), wiring.stdout)
              ExitStatus.Ok
            else
              asked.decisions.foreach(file => report(file, errors, wiring.tell))
              ExitStatus.Usage

  /** The lines that the kept run cannot follow: a decision about an item that is no candidate, and
    * an `Include` that came after `prepare`, whose item was never read.
    */
  private def unknown(lines: Vector[DecisionLine], prepared: Prepared): Vector[DecisionError] =
    val people = prepared.people.map(_.item).toSet
    val read = people ++ prepared.missing
    val unread = lines.collect {
      case DecisionLine(line, Decision.Include(item, _)) if !read.contains(item) =>
        DecisionError(
          line,
          s"${item.value} is not in the prepared run: run prepare again with these decisions, " +
            "or, if the item was merged, give its new id"
        )
    }
    (Decisions.unknown(lines, people) ++ unread).sortBy(_.line)

  /** The decisions of `file`, none without one; `None` when it has wrong lines, which are told. */
  private def decisions(file: Option[Path], tell: String => Unit): Option[Vector[DecisionLine]] =
    file.fold(Some(Vector.empty)) { path =>
      Decisions.read(Files.readString(path, UTF_8)) match
        case Right(lines) => Some(lines)
        case Left(errors) =>
          report(path, errors, tell)
          None
    }

  private def report(file: Path, errors: Vector[DecisionError], tell: String => Unit): Unit =
    errors.foreach(error =>
      tell(s"${file.toString}, line ${error.line.toString}: ${error.message}")
    )

  /** The user's cache folder, as the environment names it. */
  private def cache(env: Map[String, String]): Path =
    env
      .get(CacheVariable)
      .filterNot(_.isBlank)
      .fold(Path.of(sys.props("user.home"), HomeCache))(Path.of(_))

  /** Makes every file before the first is written, so that a failure to make one leaves none. */
  private def write(
      asked: Invocation.ListOf,
      prepared: Prepared,
      decisions: Vector[Decision],
      stdout: String => Unit
  ): Unit =
    val messages = Label.texts(Language)
    val rows = Outputs.rows(prepared, decisions)
    val files = Vector(
      "list.wiki" -> Outputs.listPage(rows, prepared.year, messages),
      "review.tsv" -> Outputs.reviewTsv(rows, prepared),
      "review.wiki" -> Outputs.reviewWiki(rows, prepared, messages),
      "press.md" -> Outputs.press(rows, prepared.year, asked.top, messages),
      "commons.tsv" -> Outputs.commonsTsv(prepared, rows),
      "wikisource.tsv" -> Outputs.wikisourceTsv(rows)
    )
    Files.createDirectories(asked.out): Unit
    files.foreach { (name, text) =>
      Files.writeString(asked.out.resolve(name), text, UTF_8): Unit
    }
    stdout(
      s"wrote ${files.size.toString} files to ${asked.out.toString}: " +
        s"${rows.count(_.listed).toString} listed of ${rows.size.toString} candidates\n"
    )

  private def failed(error: Throwable, tell: String => Unit): ExitStatus =
    def ended(text: String, status: ExitStatus): ExitStatus =
      tell(text)
      status
    error match
      case usage: UsageError                     => ended(usage.render, ExitStatus.Usage)
      case e: (OutputLost | DumpError | CutDump) => ended(e.getMessage, ExitStatus.Failed)
      case e: FileSystemException if Option(e.getFile).isDefined =>
        ended(
          s"a file could not be read or written: ${e.getFile} (${SafeError.describe(e)})",
          ExitStatus.Failed
        )
      case e: IOException =>
        ended(s"a file could not be read or written: ${SafeError.describe(e)}", ExitStatus.Failed)
      case other => ended(s"stopped: ${SafeError.describe(other)}", ExitStatus.Transport)
