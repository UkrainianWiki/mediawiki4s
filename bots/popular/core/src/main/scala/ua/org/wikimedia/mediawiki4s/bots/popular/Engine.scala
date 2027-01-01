package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{LocalDate, ZoneOffset}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.*
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.*
import ua.org.wikimedia.mediawiki4s.bots.popular.review.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.DumpSpan
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What a run tells as it goes. */
enum Event:
  /** A line for the operator. */
  case Line(text: String)

  /** The page views of a month or a day are counted, `done` of `total`. */
  case Counted(span: DumpSpan, done: Int, total: Int)

  /** How far a part of the count is, which a page may show as a bar. */
  case Advanced(progress: Progress)

  /** The line the command line prints; `None` for what is only a step on the way. */
  def line: Option[String] = this match
    case Line(text)                 => Some(text)
    case Counted(span, done, total) =>
      Some(s"page views of ${Spans.text(span)} (${done.toString} of ${total.toString})")
    case Advanced(_) => None

/** The cards' fonts and logos, loaded once. */
final case class CardAssets(fonts: Map[Face, Array[Byte]], logos: Map[String, Logo])

/** Where a run's data comes from: the network in a real run, fakes in the specs. */
trait Sources:

  /** Logs in when credentials are set, then counts and ranks `options`' period. */
  def count(options: Options, tell: Event => Unit): Report

  /** The names Wikidata suggests for `rows`' articles, by page id. */
  def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName]

  /** The cards' fonts and logos; a logo Commons lacks is told and left out. */
  def cardAssets(cache: Path, tell: Event => Unit): CardAssets

/** How a whole run ended. */
enum Outcome:
  /** Everything asked for was written. */
  case Done

  /** The review table could not be read, `why` naming it: nothing was counted. */
  case Unreadable(why: String)

  /** Rows of the review table without a page id name articles that have rows by page id too:
    * nothing was written.
    */
  case Conflicts(titles: Vector[PageTitle])

  /** The list lacks `by` articles for `--top`: nothing was written. */
  case Short(by: Int)

  /** The list was written, but the suggested names, the cards or a publication were not. */
  case Incomplete

/** The run's sequence: count, apply the review, write the list, the review table, the notes and the
  * cards, then publish the list and the cards through `publishing` as the options ask, telling each
  * step through `tell`. A failure the run cannot go past (a dump, a file, the login, a write whose
  * outcome is not known) is thrown; a failure of the names, the cards or a publication leaves the
  * list written. `today` gives the current day in UTC, which a card's description is dated with.
  */
final class Engine(
    sources: Sources,
    tell: Event => Unit,
    publishing: Option[Publishing],
    today: () => LocalDate
):

  /** An engine that publishes through `publishing`, dating the cards by the clock. */
  def this(sources: Sources, tell: Event => Unit, publishing: Option[Publishing]) =
    this(sources, tell, publishing, () => LocalDate.now(ZoneOffset.UTC))

  /** An engine that cannot publish. */
  def this(sources: Sources, tell: Event => Unit) = this(sources, tell, None)

  private def line(text: String): Unit = tell(Event.Line(text))

  /** The whole run of `options` with the review table's `decisions`, or why they cannot be read;
    * the list goes to `stdout` when `options.out` is `None`.
    */
  def run(
      options: Options,
      decisions: Either[String, Vector[Decision]],
      stdout: String => Unit
  ): Outcome =
    decisions match
      case Left(why)    => Outcome.Unreadable(why)
      case Right(found) => counted(options, found, stdout)

  private def counted(
      options: Options,
      decisions: Vector[Decision],
      stdout: String => Unit
  ): Outcome =
    val report = count(options)
    val reviewed = Review(report.ranking.rows, decisions, options.selection)
    if reviewed.conflicts.nonEmpty then
      val file = options.review.fold("the review")(_.toString)
      reviewed.conflicts.foreach(title => line(Engine.conflict(file, title)))
      Outcome.Conflicts(reviewed.conflicts)
    else if reviewed.shortBy > 0 then
      line(s"list short by ${reviewed.shortBy.toString}: raise --spare")
      Outcome.Short(reviewed.shortBy)
    else written(options, decisions, report, reviewed, stdout)

  /** The list, the review table, the notes and the cards of a whole list, then what is published.
    */
  private def written(
      options: Options,
      decisions: Vector[Decision],
      report: Report,
      reviewed: Reviewed,
      stdout: String => Unit
  ): Outcome =
    val counted = report.ranking.rows
    // The table suggests a name for every counted article; the cards need only their own rows'.
    val named =
      if options.reviewOut.isDefined then counted
      else options.cards.fold(Vector.empty)(cards => reviewed.list.take(cards.rows))
    val found = names(options, named)
    writeList(options, reviewed, stdout)
    options.reviewOut.foreach(path =>
      writeTable(path, report, decisions, found.getOrElse(Map.empty), options)
    )
    Render.notes(report, reviewed, options.selection, options.flag).foreach(line)
    val assets = () => cardAssets(options.cache)
    val drawing = options.cards.map(cards => cardsWritten(options, cards, reviewed, found, assets))
    val published = options.publish.forall(publication(options, _, reviewed, drawing))
    // A failed lookup leaves the table without suggestions and the cards unwritten: not done.
    val done = found.isDefined && !drawing.contains(Drawing.Failed) && published
    if done then Outcome.Done else Outcome.Incomplete

  /** Draws the cards of `reviewed`'s list with the suggested `names` and the fonts and logos
    * `assets` loads, and writes them to `cards.folder`, telling each file and each name cut;
    * whether nothing failed. An empty list writes nothing, told; without names (their lookup
    * failed), or when the assets, the drawing or a file fail, no card is written and the line says
    * why.
    */
  def writeCards(
      options: Options,
      cards: CardOptions,
      reviewed: Reviewed,
      names: Option[Map[PageId, DisplayName]],
      assets: () => CardAssets
  ): Boolean =
    cardsWritten(options, cards, reviewed, names, assets) != Drawing.Failed

  /** [[writeCards]], giving what the cards were drawn with when they were written. */
  private def cardsWritten(
      options: Options,
      cards: CardOptions,
      reviewed: Reviewed,
      names: Option[Map[PageId, DisplayName]],
      assets: () => CardAssets
  ): Drawing =
    (Cards.skipped(reviewed.list), names) match
      case (Some(why), _) =>
        line(why)
        Drawing.NoArticles
      case (None, None) =>
        line("cards not written: no names to give them")
        Drawing.Failed
      case (None, Some(found)) =>
        try
          val loaded = assets()
          val named = cardNames(reviewed, found, cards.rows)
          val rendered = drawn(options, cards, reviewed, named, loaded, TextForm.Text)
          val written = Cards.write(cards.folder, rendered)
          written.files.foreach(file => line(s"card: ${file.toString}"))
          written.failed.foreach((file, error) =>
            line(s"card not written: ${file.toString} (${error.getClass.getSimpleName})")
          )
          written.cut.foreach(name =>
            line(s"name cut on a card: $name; give a shorter one in card_name")
          )
          if written.failed.isEmpty then Drawing.Written(cards, named, loaded)
          else Drawing.Failed
        catch
          case NonFatal(e) =>
            line(s"cards not written: ${Cards.describe(e)}")
            Drawing.Failed

  /** Counts and ranks `options`' period, then tells when the redirects were read. The wiki's texts
    * are read first, so that a broken file of them costs no count.
    */
  def count(options: Options): Report =
    Labels.texts(options.wiki): Unit
    val report = sources.count(options, tell)
    line(s"redirects from ${report.ranking.redirectsAt.toString}")
    report

  /** The names suggested for `rows`' articles, or `None`, told, when they could not be looked up.
    */
  def names(options: Options, rows: Vector[Ranked]): Option[Map[PageId, DisplayName]] =
    if rows.isEmpty then Some(Map.empty)
    else
      try Some(sources.names(options.wiki, rows, tell))
      catch
        case NonFatal(e) =>
          line(s"suggested names not looked up: ${Cards.describe(e)}")
          None

  /** The cards' fonts and logos, under `cache`. */
  def cardAssets(cache: Path): CardAssets = sources.cardAssets(cache, tell)

  /** The names of the cards' first `slots` rows: the review's `card_name`, else the suggested name
    * (a shortened one told), else the title.
    */
  def cardNames(reviewed: Reviewed, names: Map[PageId, DisplayName], slots: Int): Vector[String] =
    reviewed.list.take(slots).map { row =>
      val id = row.article.pageId
      reviewed.cardNames.get(id) match
        case Some(name) => name
        case None       =>
          val suggested = names.get(id)
          suggested
            .flatMap(_.shortenedFrom)
            .foreach(full =>
              line(
                s"name shortened on the cards: $full -> ${suggested.fold("")(_.name)}; another in card_name"
              )
            )
          suggested.fold(row.article.title.value)(_.name)
    }

  /** The cards of the list's first rows, each named by [[cardNames]], drawn but not written. */
  def renderCards(
      options: Options,
      cards: CardOptions,
      reviewed: Reviewed,
      names: Map[PageId, DisplayName],
      assets: CardAssets
  ): Rendered =
    drawn(options, cards, reviewed, cardNames(reviewed, names, cards.rows), assets, TextForm.Text)

  /** The cards of the list's first rows with the names on them, their texts drawn as `form` says.
    */
  private def drawn(
      options: Options,
      cards: CardOptions,
      reviewed: Reviewed,
      names: Vector[String],
      assets: CardAssets,
      form: TextForm
  ): Rendered =
    Cards.render(
      reviewed.list.take(cards.rows),
      names,
      CardText.forWiki(options.wiki, options.from, options.to),
      assets.logos,
      assets.fonts,
      cards.barWidth,
      cards.rows,
      form
    )

  /** Publishes what `publish` asks for, the list and then the cards (those `drawing` wrote), the
    * cards' descriptions linking the list's page when it is published; whether all of it went
    * through, a dry run's showing included. An empty list is not saved, and in a confirmed run no
    * card is uploaded when the list was not saved, so that no card goes up without its link (a
    * replaced card keeps its first description page); a dry run shows both.
    */
  private def publication(
      options: Options,
      publish: Publish,
      reviewed: Reviewed,
      drawing: Option[Drawing]
  ): Boolean =
    publishing match
      case None =>
        line(Engine.CannotPublish)
        false
      case Some(port) =>
        val listDone =
          publish.listPage.map(page => savedList(port, options, page, reviewed))
        val cards = publish.cards.forall { cardPublish =>
          drawing match
            case _ if publish.confirm && listDone.contains(false) =>
              line("cards not published: the list was not saved")
              false
            case Some(written: Drawing.Written) =>
              publishedCards(
                port,
                options,
                publish.listPage,
                cardPublish,
                reviewed,
                written,
                Engine.ReplaceOption
              )
            case Some(Drawing.NoArticles) => true
            case _                        =>
              line("cards not published: they were not drawn")
              false
        }
        listDone.forall(identity) && cards

  /** Saves the list of `reviewed` on `page` as a run that publishes does, or shows what it would
    * save when the publishing is a dry run, telling what became of it; whether it went through.
    */
  def publishList(options: Options, page: String, reviewed: Reviewed): Boolean =
    withPort(savedList(_, options, page, reviewed))

  /** Uploads the cards of `reviewed`'s list as a run that publishes does, or shows them when the
    * publishing is a dry run: drawn as `cards` says with the suggested `names` and `assets`, their
    * descriptions linking `listPage` when given. A file that exists and is not to be replaced is
    * told with `replaceHint`, how the person asks for that. Whether all went through.
    */
  def publishCards(
      options: Options,
      cards: CardOptions,
      listPage: Option[String],
      cardPublish: CardPublish,
      reviewed: Reviewed,
      names: Map[PageId, DisplayName],
      assets: CardAssets,
      replaceHint: String
  ): Boolean =
    withPort { port =>
      Cards.skipped(reviewed.list) match
        case Some(why) =>
          line(why)
          false
        case None =>
          val written: Drawing.Written =
            new Drawing.Written(cards, cardNames(reviewed, names, cards.rows), assets)
          publishedCards(port, options, listPage, cardPublish, reviewed, written, replaceHint)
    }

  private def withPort(publish: Publishing => Boolean): Boolean =
    publishing.fold {
      line(Engine.CannotPublish)
      false
    }(publish)

  /** Saves the list as a wikitable on `page`, telling what became of it; whether it went through.
    */
  private def savedList(
      port: Publishing,
      options: Options,
      page: String,
      reviewed: Reviewed
  ): Boolean =
    if reviewed.list.isEmpty then
      line(s"$page not saved: the list has no articles")
      false
    else
      val list =
        Render.list(reviewed.list, Format.Wiki, Labels.forWiki(options.wiki), options.flag)
      port.saveList(page, list, ListPage.summary(options.wiki, options.from, options.to)) match
        case ListSaved.Saved =>
          line(s"saved $page")
          true
        case ListSaved.Unchanged =>
          line(s"$page unchanged")
          true
        case ListSaved.DryRun(before, after) =>
          line(s"page $page:")
          PageDiff.lines(before, after).foreach(line)
          true
        case ListSaved.Refused(why) =>
          line(s"$page not saved: $why")
          false

  /** Uploads the cards `written` drew, drawn again with their texts as outlines, each with its
    * description page (dated with the day read once, linking `listPage` when given): none when a
    * text needs shaping the outlines lack or a file exists that is not to be replaced, and none
    * after one the wiki stops; whether all went through.
    */
  private def publishedCards(
      port: Publishing,
      options: Options,
      listPage: Option[String],
      cardPublish: CardPublish,
      reviewed: Reviewed,
      written: Drawing.Written,
      replaceHint: String
  ): Boolean =
    val assets = written.assets
    val glyphs = CheckedGlyphs(FontGlyphs(assets.fonts))
    val form = TextForm.Outlines(glyphs)
    val outlined =
      try Right(drawn(options, written.cards, reviewed, written.names, assets, form))
      catch case NonFatal(e) => Left(Cards.describe(e))
    outlined match
      case Left(why) =>
        line(s"cards not published: $why")
        false
      case Right(rendered) =>
        val day = today()
        val uploads = rendered.svgs.map(
          cardUpload(port, options, day, listPage, cardPublish, assets, _)
        )
        val unshaped = uploads.iterator
          .flatMap(upload =>
            glyphs
              .problem(upload.file.look)
              .map(why =>
                s"${upload.file.name}: not published, its text needs shaping the outlines lack " +
                  s"($why)"
              )
          )
          .nextOption()
        unshaped match
          case Some(refusal) =>
            line(refusal)
            false
          case None =>
            val existing = port.cardsExisting(uploads.map(_.file.name))
            val refused =
              if cardPublish.replace then Vector.empty
              else uploads.map(_.file.name).filter(existing.contains)
            refused.foreach(name => line(s"$name exists on Commons: $replaceHint"))
            refused.isEmpty && uploads.forall(upload =>
              uploaded(port, upload, cardPublish.replace, existing.contains(upload.file.name))
            )

  /** A drawn card as the file to upload, with its name and description page made on `day`. */
  private def cardUpload(
      port: Publishing,
      options: Options,
      day: LocalDate,
      listPage: Option[String],
      cardPublish: CardPublish,
      assets: CardAssets,
      svg: RenderedSvg
  ): Engine.CardUpload =
    val prefix =
      cardPublish.prefix.getOrElse(CardFiles.defaultPrefix(options.wiki))
    val description = CardDescription(
      options.wiki,
      options.from,
      options.to,
      day,
      port.account.getOrElse(Engine.UnknownAuthor),
      listPage,
      cardPublish.licence,
      cardPublish.categories,
      svg.look.logoFiles.filter(assets.logos.contains)
    )
    val name = CardFiles.name(prefix, svg.look, svg.shape, options.from, options.to)
    Engine.CardUpload(
      CardFile(name, svg.look, svg.shape, CardFiles.description(description)),
      svg.svg
    )

  /** Uploads one card, over the file Commons holds under its name when `exists`, telling what
    * became of it; whether it went through. Commons keeps an existing file's description page, so a
    * replaced card's is told as staying as it is, not as the new one.
    */
  private def uploaded(
      port: Publishing,
      upload: Engine.CardUpload,
      replace: Boolean,
      exists: Boolean
  ): Boolean =
    val file = upload.file
    port.uploadCard(file, upload.svg.getBytes(UTF_8), replace) match
      case CardUploaded.Uploaded =>
        line(if exists then s"${file.name}: replaced; ${Engine.KeptDescription}"
        else s"uploaded ${file.name}")
        true
      case CardUploaded.Unchanged =>
        line(s"${file.name} unchanged on Commons")
        true
      case CardUploaded.DryRun if exists =>
        line(s"file ${file.name}: would replace the file there; ${Engine.KeptDescription}")
        true
      case CardUploaded.DryRun =>
        line(s"file ${file.name}:")
        file.description.linesIterator.foreach(line)
        true
      case CardUploaded.Stopped(why) =>
        line(s"${file.name} not uploaded: $why")
        false

  /** The list in `options.format`, to `options.out`, else to `stdout`. */
  def writeList(options: Options, reviewed: Reviewed, stdout: String => Unit): Unit =
    val list =
      Render.list(reviewed.list, options.format, Labels.forWiki(options.wiki), options.flag)
    options.out match
      case Some(path) => Files.writeString(path, list): Unit
      case None       => stdout(list)

  /** The review table at `path`: the counted articles with the decisions on them and the suggested
    * `names`, then the decisions' rows for articles this count lacks; told when written.
    */
  def writeTable(
      path: Path,
      report: Report,
      decisions: Vector[Decision],
      names: Map[PageId, DisplayName],
      options: Options
  ): Unit =
    val suggested = names.view.mapValues(_.name).toMap
    val table = Review.table(report.ranking.rows, decisions, suggested, options.flag)
    ReviewFiles.write(path, Iterator(ReviewTable.write(table, options.allTraffic)))
    line(s"review table: ${path.toString}")

/** What became of the cards a run asked for. */
private enum Drawing:
  /** Written as `cards` asked, with the names on them and the fonts and logos they were drawn with,
    * loaded once: the published cards are drawn with them too.
    */
  case Written(cards: CardOptions, names: Vector[String], assets: CardAssets)

  /** None drawn, for a list without articles. */
  case NoArticles

  /** Not written, told. */
  case Failed

object Engine:

  /** How the command line asks for the cards that are on Commons to be replaced. */
  private val ReplaceOption = "give --replace-cards"

  private val CannotPublish = "nothing published: this run cannot publish"

  /** The author a description names when no account publishes: a dry run without a login. */
  val UnknownAuthor: String = "{account}"

  /** What becomes of a replaced card's description page: `Upload.publish` of the stashed file sends
    * no text, and MediaWiki keeps an existing file page's text.
    */
  private val KeptDescription = "its description page stays as it is"

  /** A card to upload: its file and its SVG. */
  private final case class CardUpload(file: CardFile, svg: String)

  /** The line of an article that the review table at `file` names twice, by page id and by title
    * alone: which to keep is the person's, in the file. A front end that saves decisions into the
    * file appends what applies to it.
    */
  def conflict(file: String, title: PageTitle): String =
    s"$file: two rows for ${title.value}, one by page_id and one by title alone: delete one of them " +
      "from the file"
