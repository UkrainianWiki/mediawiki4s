package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.{Files, Path}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.*
import ua.org.wikimedia.mediawiki4s.bots.popular.review.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** What a run tells as it goes: a line, or a dump file counted (`done` of `total`). */
enum Event:
  case Line(line: String)
  case Counted(file: String, done: Int, total: Int)

  /** The line the command line prints: the text, or `counted {file}`. */
  def text: String = this match
    case Line(line)          => line
    case Counted(file, _, _) => s"counted $file"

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
  case Conflicts(titles: Vector[String])

  /** The list lacks `by` articles for `--top`: nothing was written. */
  case Short(by: Int)

  /** The list was written, but the suggested names or the cards were not. */
  case Incomplete

/** The run's sequence: count, apply the review, write the list, the review table, the notes and the
  * cards, telling each step through `tell`. A failure the run cannot go past (a dump, a file, the
  * login) is thrown; a failure of the names or the cards leaves the list written.
  */
final class Engine(sources: Sources, tell: Event => Unit):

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

  /** The list, the review table, the notes and the cards of a whole list. */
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
    // A failed lookup leaves the table without suggestions and the cards unwritten: not done.
    val lookup = if found.isDefined then Outcome.Done else Outcome.Incomplete
    options.cards.fold(lookup)(cards =>
      if writeCards(options, cards, reviewed, found, () => cardAssets(options.cache)) then lookup
      else Outcome.Incomplete
    )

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
    (Cards.skipped(reviewed.list), names) match
      case (Some(why), _) =>
        line(why)
        true
      case (None, None) =>
        line("cards not written: no names to give them")
        false
      case (None, Some(found)) =>
        try
          val rendered = renderCards(options, cards, reviewed, found, assets())
          val written = Cards.write(cards.folder, rendered)
          written.files.foreach(file => line(s"card: ${file.toString}"))
          written.cut.foreach(name =>
            line(s"name cut on a card: $name; give a shorter one in card_name")
          )
          true
        catch
          case NonFatal(e) =>
            line(s"cards not written: ${Cards.describe(e)}")
            false

  /** Counts and ranks `options`' period, then tells when the redirects were read. */
  def count(options: Options): Report =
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
          suggested.fold(row.article.title)(_.name)
    }

  /** The cards of the list's first rows, each named by [[cardNames]], drawn but not written. */
  def renderCards(
      options: Options,
      cards: CardOptions,
      reviewed: Reviewed,
      names: Map[PageId, DisplayName],
      assets: CardAssets
  ): Rendered =
    Cards.render(
      reviewed.list.take(cards.rows),
      cardNames(reviewed, names, cards.rows),
      CardText.forWiki(options.wiki, options.from, options.to),
      assets.logos,
      assets.fonts,
      cards.barWidth,
      cards.rows
    )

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

object Engine:

  /** The line of an article that the review table at `file` names twice, by page id and by title
    * alone: which to keep is the person's, in the file, and a count reads it again. A decision
    * saved in the UI before that rewrites both rows, so the line says to count first.
    */
  def conflict(file: String, title: String): String =
    s"$file: two rows for $title, one by page_id and one by title alone: delete one of them " +
      "from the file, then count again; a decision saved before that writes both back"
