package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{IOException, PrintStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{LocalDate, ZoneOffset}

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, SafeError, Site}
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.pageviews.*
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** The entry point: the list goes to the standard output or `--out`, the notes and the progress to
  * the standard error. It reads only, without a login.
  */
object Main:

  def main(args: Array[String]): Unit =
    val today = LocalDate.now(ZoneOffset.UTC)
    val status = Options.parse(args.toVector, today, defaultCache(sys.env)) match
      case Left(stop) =>
        tell(stop.text)
        if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage
      case Right(options) => guarded(run(options))
    sys.exit(status.code)

  private def tell(line: String): Unit = System.err.print(line + "\n")

  /** A `PrintStream` keeps a failed write to itself. */
  private[popular] def write(out: PrintStream, text: String): Unit =
    out.print(text)
    if out.checkError() then throw IOException("the list was not written whole")

  private[popular] def defaultCache(env: Map[String, String]): Path =
    val caches = env.get("XDG_CACHE_HOME").filter(_.nonEmpty).map(Path.of(_))
    caches
      .getOrElse(Path.of(sys.props("user.home"), ".cache"))
      .resolve("mediawiki4s")
      .resolve("pageviews")

  private def guarded(body: => Unit): ExitStatus =
    try
      body
      ExitStatus.Ok
    catch
      case e: UsageError =>
        tell(e.render)
        ExitStatus.Usage
      case e: PageviewsError =>
        tell(e.getMessage)
        ExitStatus.Failed
      case e: IOException =>
        tell(s"a file could not be read or written: ${SafeError.describe(e)}")
        ExitStatus.Failed
      case NonFatal(e) =>
        tell(s"stopped: ${SafeError.describe(e)}")
        ExitStatus.Transport

  private def run(options: Options): Unit =
    val exclusions = options.exclusions
      .fold(Map.empty)(path => Run.exclusions(Files.readAllLines(path, UTF_8).asScala.toVector))
    val userAgent = UserAgent.fromEnv
    val config = BotConfig.forSite(
      Site.wikimedia(options.wiki, s"https://${options.wiki}.org"),
      userAgent,
      tell
    )
    val backend = DefaultSyncBackend()
    try
      val http = Http(backend, userAgent, wait => Thread.sleep(wait.toMillis))
      val dumps = Dumps(http, SliceStore(options.cache), Dumps.Root)
      val api = PageviewsApi(http, PageviewsApi.Root)
      val views = new ViewSource:
        def allTraffic(title: String): Long =
          api.article(options.wiki, title, Agent.All, options.from, options.to)
        def wikiTotal: Long =
          api.total(options.wiki, Agent.User, options.from, options.to)
      def counts(file: DumpFile): SliceCounts =
        tell(s"reading ${file.name}")
        dumps.counts(options.wiki, file)
      val report =
        Run(options, counts, views, WikiPageDirectory(Wiki(config, backend)), exclusions).report()
      val list = Render.list(report.ranking, options.format)
      options.out match
        case Some(path) => Files.writeString(path, list): Unit
        case None       => write(System.out, list)
      Render.notes(report).foreach(tell)
    finally backend.close()
