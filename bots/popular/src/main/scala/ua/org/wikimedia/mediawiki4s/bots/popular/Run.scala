package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.bots.FanOut
import ua.org.wikimedia.mediawiki4s.pageviews.{Agent, DumpFile, DumpSpan, SliceCounts}

/** One run: counts the period's dump files, ranks the articles the list and its spare rows need
  * ([[Options.counted]]) and, when asked, adds all traffic.
  *
  * @param counts
  *   gives the counts of the wiki's part of each dump file, in their order
  */
final class Run(
    options: Options,
    counts: (Vector[DumpFile], SliceCounts => Unit) => Unit,
    views: ViewSource,
    directory: PageDirectory
):

  def report(): Report =
    val files =
      DumpSpan.covering(options.from, options.to).map(DumpFile(_, Agent.User))
    val tally = Tally.of(counts(files, _))
    val ranking = Ranker(tally, directory).rank(options.counted)
    val rows = if options.allTraffic then withAllTraffic(ranking.rows) else ranking.rows
    Report(
      options.wiki,
      options.from,
      options.to,
      ranking.copy(rows = rows),
      tally.total,
      views.wikiTotal
    )

  /** The views of the article's title and of every redirect to it. */
  private def withAllTraffic(rows: Vector[Ranked]): Vector[Ranked] =
    val redirects = directory.redirectsOf(rows.map(_.article.pageId))
    FanOut
      .each(rows, Some(Run.Readers)) { row =>
        val titles = redirects.getOrElse(row.article.pageId, Vector.empty).map(_.title)
        // Renamed after the ranking, the stored title is now one of the redirects.
        val all = (row.article.title +: titles).distinct.map(views.allTraffic).sum
        row.copy(allTraffic = Some(all))
      }
      .map(_.fold(error => throw error, identity))

object Run:
  /** Articles whose traffic is asked for at once. */
  private val Readers = 4
