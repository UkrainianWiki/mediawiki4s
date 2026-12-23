package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Review, Reviewed}

/** The list and the notes to it as text. */
object Render:

  private val Percent = 100
  private val SmallGap = 0.01

  /** The list, numbered from 1, in `format`. */
  def list(list: Vector[Ranked], format: Format, labels: Labels, flag: MobileFlag): String =
    val rows = list.zipWithIndex.map((row, index) => (index + 1, row))
    val lines = format match
      case Format.Text => text(rows, flag)
      case Format.Tsv  => tsv(rows)
      case Format.Wiki => wiki(rows, labels)
    lines.mkString("", "\n", "\n")

  private def hasAll(rows: Vector[(Int, Ranked)]) =
    rows.exists((_, row) => row.allTraffic.isDefined)

  private def share(row: Ranked): String =
    s"${math.round(row.views.mobileShare * Percent).toString}%"

  private def text(rows: Vector[(Int, Ranked)], flag: MobileFlag): Vector[String] =
    val header = Vector("#", "readers") ++ Option.when(hasAll(rows))("all") ++
      Vector("mobile", "article")
    val cells = rows.map((rank, row) =>
      Vector(rank.toString, row.views.total.toString) ++ row.allTraffic.map(_.toString) ++
        Vector(share(row) + (if flag.flags(row.views) then " ?" else ""), row.article.title)
    )
    val table = header +: cells
    val widths = header.indices.map(column => table.map(_(column).length).max)
    table.map(line =>
      line.init
        .zip(widths)
        .map((cell, width) => " " * (width - cell.length) + cell)
        .mkString("", "  ", "  ") + line.last
    )

  private def tsv(rows: Vector[(Int, Ranked)]): Vector[String] =
    "rank\ttitle\tpage_id\treaders\tdesktop\tmobile\tall_traffic" +: rows.map((rank, row) =>
      Vector(
        rank.toString,
        row.article.title,
        row.article.pageId.value.toString,
        row.views.total.toString,
        row.views.desktop.toString,
        row.views.mobile.toString,
        row.allTraffic.fold("")(_.toString)
      ).mkString("\t")
    )

  private def wiki(rows: Vector[(Int, Ranked)], labels: Labels): Vector[String] =
    def number(n: Long) = s"{{formatnum:${n.toString}}}"
    val header = Vector(labels.rank, labels.article, labels.readers) ++
      Option.when(hasAll(rows))(labels.all)
    Vector("{| class=\"wikitable sortable\"", header.mkString("! ", " !! ", "")) ++
      rows.flatMap((rank, row) =>
        Vector(
          "|-",
          (Vector(rank.toString, s"[[${row.article.title}]]", number(row.views.total)) ++
            row.allTraffic.map(number)).mkString("| ", " || ", "")
        )
      ) :+ "|}"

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
