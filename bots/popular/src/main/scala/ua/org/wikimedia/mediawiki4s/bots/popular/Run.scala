package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.bots.FanOut
import ua.org.wikimedia.mediawiki4s.pageviews.{Agent, DumpFile, DumpSpan, SliceCounts}

/** One run: counts the period's dump files, ranks the articles and, when asked, adds all traffic.
  *
  * @param counts
  *   the wiki's part of a dump file, counted
  */
final class Run(
    options: Options,
    counts: DumpFile => SliceCounts,
    views: ViewSource,
    directory: PageDirectory,
    exclusions: Map[String, String]
):

  def report(): Report =
    val files =
      DumpSpan.covering(options.from, options.to).map(DumpFile(_, Agent.User))
    val tally = Tally.of(files.iterator.map(counts))
    val ranking = Ranker(tally, directory, exclusions).rank(options.selection)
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
    FanOut
      .each(rows, Some(Run.Readers)) { row =>
        val title = row.article.title
        val all = (title +: directory.redirectsTo(row.article)).map(views.allTraffic).sum
        row.copy(allTraffic = Some(all))
      }
      .map(_.fold(error => throw error, identity))

object Run:
  /** Articles whose traffic is asked for at once. */
  private val Readers = 4

  /** The lines of an exclusion file: a title, then after a tab the reason. Blank lines and lines
    * that start with `#` are skipped.
    */
  def exclusions(lines: Seq[String]): Map[String, String] =
    lines
      .filterNot(line => line.isBlank || line.startsWith("#"))
      .map { line =>
        val title = line.takeWhile(_ != '\t')
        title.replace('_', ' ').trim -> line.drop(title.length).trim
      }
      .toMap
      .view
      .mapValues(why => if why.isEmpty then "no reason given" else why)
      .toMap
