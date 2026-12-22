package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{IOException, PrintStream}
import java.nio.file.Files
import java.time.{Instant, LocalDate, ZoneOffset}

import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.*
import ua.org.wikimedia.mediawiki4s.bots.popular.review.*
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, SafeError, Site}
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.*
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** The entry point: the list goes to the standard output or `--out`, the notes and the progress to
  * the standard error. It reads only, without a login.
  */
object Main:
  private val Commons = "commons.wikimedia"
  private val Wikidata = "www.wikidata"
  private[popular] val FontsFolder = "fonts"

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
    // The review is read before anything is counted, so a wrong table costs no download.
    options.review.fold(Right(Vector.empty))(ReviewFiles.read) match
      case Left(why) =>
        tell(why)
        ExitStatus.Usage
      case Right(decisions) => counted(options, decisions)

  private def counted(options: Options, decisions: Vector[Decision]): ExitStatus =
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
        Run(options, counts, views, WikiPageDirectory(Wiki(config, backend), () => Instant.now()))
          .report()
      val reviewed = Review(report.ranking.rows, decisions, options.selection)
      if reviewed.conflicts.nonEmpty then
        val file = options.review.fold("the review")(_.toString)
        reviewed.conflicts.foreach(title =>
          tell(s"$file: two rows for $title, one by page_id and one by title alone: keep one")
        )
        ExitStatus.Usage
      else if reviewed.shortBy > 0 then
        tell(s"list short by ${reviewed.shortBy.toString}: raise --spare")
        ExitStatus.Failed
      else written(options, decisions, report, reviewed, backend, userAgent)
    finally backend.close()

  /** The list, the review table, the notes and the cards of a whole list. */
  private def written(
      options: Options,
      decisions: Vector[Decision],
      report: Report,
      reviewed: Reviewed,
      backend: Backend[Identity],
      userAgent: UserAgent
  ): ExitStatus =
    val counted = report.ranking.rows
    // The table suggests a name for every counted article; the cards need only their own rows'.
    val named =
      if options.reviewOut.isDefined then counted
      else options.cards.fold(Vector.empty)(cards => reviewed.list.take(cards.rows))
    val names =
      try Some(suggestedNames(options, named, backend, userAgent))
      catch
        case NonFatal(e) =>
          tell(s"suggested names not looked up: ${Cards.describe(e)}")
          None
    val list =
      Render.list(reviewed.list, options.format, Labels.forWiki(options.wiki), options.flag)
    options.out match
      case Some(path) => Files.writeString(path, list): Unit
      case None       => write(System.out, list)
    options.reviewOut.foreach { path =>
      val suggested = names.getOrElse(Map.empty).view.mapValues(_.name).toMap
      val table = Review.table(counted, decisions, suggested, options.flag)
      ReviewFiles.write(path, Iterator(ReviewTable.write(table, options.allTraffic)))
      tell(s"review table: ${path.toString}")
    }
    Render.notes(report, reviewed, options.selection, options.flag).foreach(tell)
    // A failed lookup leaves the table without suggestions and the cards unwritten: not done.
    val lookup = if names.isDefined then ExitStatus.Ok else ExitStatus.Failed
    options.cards.fold(lookup)(cards =>
      (Cards.skipped(reviewed.list), names) match
        case (Some(why), _) =>
          tell(why)
          lookup
        case (None, None) =>
          tell("cards not written: no names to give them")
          ExitStatus.Failed
        case (None, Some(found)) =>
          try
            writeCards(options, cards, reviewed, found, backend, userAgent)
            ExitStatus.Ok
          catch
            case NonFatal(e) =>
              tell(s"cards not written: ${Cards.describe(e)}")
              ExitStatus.Failed
    )

  private def wikimedia(id: String, backend: Backend[Identity], userAgent: UserAgent) =
    Wiki(BotConfig.forSite(Site.wikimedia(id, s"https://$id.org"), userAgent, tell), backend)

  /** The names Wikidata suggests for `rows`' articles, by page id. */
  private def suggestedNames(
      options: Options,
      rows: Vector[Ranked],
      backend: Backend[Identity],
      userAgent: UserAgent
  ): Map[PageId, DisplayName] =
    if rows.isEmpty then Map.empty
    else
      val language = options.wiki.takeWhile(_ != '.')
      val source =
        WikidataNames(wikimedia(Wikidata, backend, userAgent), SiteId(options.wiki), language)
      val names = DisplayNames.names(rows.map(_.article.title), source, language)
      rows.map(_.article.pageId).zip(names).toMap

  /** The cards after the list, so a failure here leaves the list written. Each is named by the
    * review's `card_name`, else the suggested name, else the title.
    */
  private def writeCards(
      options: Options,
      cards: CardOptions,
      reviewed: Reviewed,
      names: Map[PageId, DisplayName],
      backend: Backend[Identity],
      userAgent: UserAgent
  ): Unit =
    val fetch = HttpFetch(backend, userAgent)
    val fonts = Fonts.load(options.cache.resolve(FontsFolder), fetch)
    val files = Look.All.flatMap(_.logoFiles).distinct
    val logos = Logos.load(wikimedia(Commons, backend, userAgent), files, Cards.LogoWidth, fetch)
    files.filterNot(logos.contains).foreach(file => tell(s"logo not found on Commons: $file"))
    val rows = reviewed.list.take(cards.rows)
    val cardNames = rows.map { row =>
      val id = row.article.pageId
      reviewed.cardNames.get(id) match
        case Some(name) => name
        case None       =>
          val suggested = names.get(id)
          suggested
            .flatMap(_.shortenedFrom)
            .foreach(full =>
              tell(
                s"name shortened on the cards: $full -> ${suggested.fold("")(_.name)}; another in card_name"
              )
            )
          suggested.fold(row.article.title)(_.name)
    }
    val text = CardText.forWiki(options.wiki, options.from, options.to)
    val written =
      Cards.write(cards.folder, rows, cardNames, text, logos, fonts, cards.barWidth, cards.rows)
    written.files.foreach(file => tell(s"card: ${file.toString}"))
    written.cut.foreach(name => tell(s"name cut on a card: $name; give a shorter one in card_name"))
