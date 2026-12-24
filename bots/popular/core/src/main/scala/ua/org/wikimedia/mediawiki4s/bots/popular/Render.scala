package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Review, Reviewed}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, TextTable, Tsv, WikiTable}

/** The list and the notes to it as text. */
object Render:

  private val Percent = 100
  private val SmallGap = 0.01

  /** The list, numbered from 1, in `format`. */
  def list(list: Vector[Ranked], format: Format, labels: Labels, flag: MobileFlag): String =
    val rows = list.zipWithIndex.map((row, index) => Numbered(index + 1, row))
    val all = list.exists(_.allTraffic.isDefined)
    format match
      case Format.Text => TextTable(None).text(text(all, flag), rows)
      case Format.Tsv  => Tsv.text(tsv, rows)
      case Format.Wiki =>
        WikiTable(WikiTable.Options(WikiClass, None, Set(labels.readers, labels.all)))
          .text(wiki(all, labels), rows)

  /** A row of the list with its place. */
  private final case class Numbered(rank: Int, row: Ranked)

  private val WikiClass = "wikitable sortable"

  private def share(row: Ranked): String =
    s"${math.round(row.views.mobileShare * Percent).toString}%"

  private def allColumn(header: String, all: Boolean): Vector[Column[Numbered]] =
    Vector(Column.optionalLong[Numbered](header)(_.row.allTraffic)).filter(_ => all)

  private def text(all: Boolean, flag: MobileFlag): Columns[Numbered] =
    Columns(
      (Vector(
        Column.int[Numbered]("#")(_.rank),
        Column.long[Numbered]("readers")(_.row.views.total)
      ) ++ allColumn("all", all) ++ Vector(
        Column.text[Numbered]("mobile")(numbered =>
          share(numbered.row) + (if flag.flags(numbered.row.views) then " ?" else "")
        ),
        Column.text[Numbered]("article")(_.row.article.title.value)
      ))*
    )

  private val tsv: Columns[Numbered] = Columns(
    Column.int("rank")(_.rank),
    Column.text("title")(_.row.article.title.value),
    Column.long("page_id")(_.row.article.pageId.value),
    Column.long("readers")(_.row.views.total),
    Column.long("desktop")(_.row.views.desktop),
    Column.long("mobile")(_.row.views.mobile),
    Column.optionalLong("all_traffic")(_.row.allTraffic)
  )

  private def wiki(all: Boolean, labels: Labels): Columns[Numbered] =
    Columns(
      (Vector(
        Column.int[Numbered](labels.rank)(_.rank),
        Column.page[Numbered](labels.article)(_.row.article.title),
        Column.long[Numbered](labels.readers)(_.row.views.total)
      ) ++ allColumn(labels.all, all))*
    )

  /** The two totals differ a little for a month whose dump was made again, and much when a file was
    * not read whole or the API lacks days.
    */
  private def totals(dumps: Long, api: Long): String =
    val both = s"the dumps have ${dumps.toString} views, the REST API ${api.toString}"
    val apart = math.abs(dumps - api).toDouble / math.max(1, math.max(dumps, api))
    if dumps == api then s"check: the dumps' ${dumps.toString} views are the REST API's total"
    else if apart <= SmallGap then
      s"check: $both, less than 1% apart (a dump that was made again differs a little)"
    else s"WARNING: $both; the list may be incomplete"

  /** What a person must know about the list, a line each: the period, the check of the totals, the
    * articles to look at, what was left out and why, and what the review did.
    */
  def notes(
      report: Report,
      reviewed: Reviewed,
      selection: Selection,
      flag: MobileFlag
  ): Vector[String] =
    val period =
      s"${report.wiki}, ${report.from.toString} to ${report.to.toString}: " +
        s"${reviewed.list.size.toString} articles, ranked by readers' views"
    val check = totals(report.dumpTotal, report.apiTotal)
    val from = report.ranking.redirectSource match
      case RedirectSource.Api       => " from the wiki's API"
      case RedirectSource.Dump(run) =>
        s": the dump of ${run.toString} and the recent changes since"
    val redirects = s"redirects read ${report.ranking.redirectsAt.toString}$from"
    val combined = reviewed.list.flatMap(row =>
      report.ranking.combined.get(row.article.pageId).map { parts =>
        val named = parts.parts.map(part => s"${part.title} ${part.views.toString}")
        val more = Option.when(parts.more > 0)(s"${parts.more.toString} more")
        s"combined: ${row.article.title} = ${(named ++ more).mkString(" + ")}"
      }
    )
    val lopsided = reviewed.list
      .filter(row => flag.flags(row.views))
      .map(row => s"look at: ${row.article.title} (${share(row)} mobile), perhaps not readers")
    val leftOut = (reviewed.leftOut ++ report.ranking.deleted)
      .sortBy(out => (-out.views, out.title))
      .map { out =>
        val why = out.reason match
          case Reason.Excluded(text) => s"excluded: $text"
          case Reason.Deleted        => "deleted since"
        s"left out: ${out.title}, ${out.views.toString} views, $why"
      }
    Vector(period, check, redirects) ++ combined ++ lopsided ++ leftOut ++
      Review.notes(reviewed, selection)
