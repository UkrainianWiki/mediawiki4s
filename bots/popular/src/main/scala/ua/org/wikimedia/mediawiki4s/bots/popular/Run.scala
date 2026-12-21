package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.bots.FanOut
import ua.org.wikimedia.mediawiki4s.pageviews.{Agent, DumpFile, DumpSpan, SliceCounts}

/** One run: counts the period's dump files, ranks the articles and, when asked, adds all traffic.
  *
  * @param counts
  *   gives the counts of the wiki's part of each dump file, in their order
  */
final class Run(
    options: Options,
    counts: (Vector[DumpFile], SliceCounts => Unit) => Unit,
    views: ViewSource,
    directory: PageDirectory,
    exclusions: Exclusions
):

  def report(): Report =
    val files =
      DumpSpan.covering(options.from, options.to).map(DumpFile(_, Agent.User))
    val tally = Tally.of(counts(files, _))
    val ranked = Ranker(tally, directory, exclusions.all).rank(options.selection)
    // The wiki's own list names pages that are not read in every period: only the operator's
    // titles are checked for typing errors.
    val ranking =
      ranked.copy(unusedExclusions = ranked.unusedExclusions.filter(exclusions.operator.contains))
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

  /** The list kept for `wiki` in the bot's resources (`exclusions/{wiki}.tsv`); empty when it has
    * none.
    */
  def wikiExclusions(wiki: String): Map[String, String] =
    Option(getClass.getResourceAsStream(s"exclusions/$wiki.tsv")).fold(Map.empty) { in =>
      try exclusions(String(in.readAllBytes, UTF_8).linesIterator.toVector)
      finally in.close()
    }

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
