package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{IOException, PrintStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.{LocalDate, ZoneOffset}

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.*
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, SafeError, Site}
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.pageviews.*
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** The entry point: the list goes to the standard output or `--out`, the notes and the progress to
  * the standard error. It reads only, without a login.
  */
object Main:
  private val Commons = "commons.wikimedia"
  private val Wikidata = "www.wikidata"
  private val FontsFolder = "fonts"

  def main(args: Array[String]): Unit =
    val today = LocalDate.now(ZoneOffset.UTC)
    val status = Options.parse(args.toVector, today, SliceStore.defaultFolder(sys.env)) match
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

  private def guarded(body: => ExitStatus): ExitStatus =
    try body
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

  private def run(options: Options): ExitStatus =
    val exclusions = Exclusions(
      if options.wikiExclusions then Run.wikiExclusions(options.wiki) else Map.empty,
      options.exclusions
        .fold(Map.empty)(path => Run.exclusions(Files.readAllLines(path, UTF_8).asScala.toVector))
    )
    val userAgent = UserAgent.fromEnv
    val config = BotConfig.forSite(
      Site.wikimedia(options.wiki, s"https://${options.wiki}.org"),
      userAgent,
      tell
    )
    val backend = DefaultSyncBackend()
    try
      val http = Http(backend)
      val dumps = Dumps(http, SliceStore(options.cache), options.connections)
      val api = PageviewsApi(http)
      val views = new ViewSource:
        def allTraffic(title: String): Long =
          api.article(options.wiki, title, Agent.All, options.from, options.to)
        def wikiTotal: Long =
          api.total(options.wiki, Agent.User, options.from, options.to)
      def counts(files: Vector[DumpFile], use: SliceCounts => Unit): Unit =
        tell(s"reading ${files.size.toString} files, ${Dumps.FilesAtOnce.toString} at once")
        dumps.counts(options.wiki, files) { slice =>
          tell(s"counted ${slice.file.name}")
          use(slice)
        }
      val report =
        Run(options, counts, views, WikiPageDirectory(Wiki(config, backend)), exclusions).report()
      val list =
        Render.list(report.ranking, options.format, Labels.forWiki(options.wiki), options.flag)
      options.out match
        case Some(path) => Files.writeString(path, list): Unit
        case None       => write(System.out, list)
      Render.notes(report, options.flag).foreach(tell)
      options.cards.fold(ExitStatus.Ok)(cards =>
        Cards.skipped(report.ranking.rows) match
          case Some(why) =>
            tell(why)
            ExitStatus.Ok
          case None =>
            try
              writeCards(options, cards, report, backend, userAgent)
              ExitStatus.Ok
            catch
              case NonFatal(e) =>
                tell(s"cards not written: ${Cards.describe(e)}")
                ExitStatus.Failed
      )
    finally backend.close()

  /** The cards after the list, so a failure here leaves the list written. */
  private def writeCards(
      options: Options,
      cards: CardOptions,
      report: Report,
      backend: Backend[Identity],
      userAgent: UserAgent
  ): Unit =
    def wiki(id: String) =
      Wiki(BotConfig.forSite(Site.wikimedia(id, s"https://$id.org"), userAgent, tell), backend)
    val fetch = HttpFetch(backend, userAgent)
    val fonts = Fonts.load(options.cache.resolve(FontsFolder), fetch)
    val files = Look.All.flatMap(_.logoFiles).distinct
    val logos = Logos.load(wiki(Commons), files, Cards.LogoWidth, fetch)
    files.filterNot(logos.contains).foreach(file => tell(s"logo not found on Commons: $file"))
    val titles = report.ranking.rows.take(cards.rows).map(_.article.title)
    val language = options.wiki.takeWhile(_ != '.')
    val overrides = cards.names.fold(Map.empty)(path =>
      DisplayNames.read(Files.readAllLines(path, UTF_8).asScala.toVector)
    )
    val names = DisplayNames.names(
      titles,
      WikidataNames(wiki(Wikidata), SiteId(options.wiki), language),
      overrides,
      language
    )
    names.foreach(named =>
      named.shortenedFrom.foreach(full =>
        tell(s"name shortened on the cards: $full -> ${named.name}; another with --names")
      )
    )
    val text = CardText.forWiki(options.wiki, options.from, options.to)
    val written =
      Cards.write(
        cards.folder,
        report.ranking.rows,
        names.map(_.name),
        text,
        logos,
        fonts,
        cards.barWidth,
        cards.rows
      )
    written.files.foreach(file => tell(s"card: ${file.toString}"))
    written.cut.foreach(name => tell(s"name cut on a card: $name; give a shorter one with --names"))
