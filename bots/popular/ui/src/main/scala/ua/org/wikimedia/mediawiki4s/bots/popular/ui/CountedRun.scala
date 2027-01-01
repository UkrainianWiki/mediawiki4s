package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.DisplayName
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, Review, Reviewed, TableRow}
import ua.org.wikimedia.mediawiki4s.bots.popular.{Engine, Field, Options, Report}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** A count that has ended: what was asked, the review table it was read with and its decisions, the
  * report, and the names Wikidata suggests for every counted row (`None` when they could not be
  * looked up, as the run's lines tell). `decisions` are a person's; the articles the mobile limits
  * leave out besides are in [[settled]].
  */
final case class CountedRun(
    options: Options,
    reviewPath: Path,
    report: Report,
    decisions: Vector[Decision],
    names: Option[Map[PageId, DisplayName]]
):
  /** The person's decisions, and the articles left out since the mobile limits flag them and the
    * person did not decide on them.
    */
  def settled: Vector[Decision] =
    Review.prefilled(report.ranking.rows, decisions, options.flag)

  /** The review applied to the count. */
  def reviewed: Reviewed = Review(report.ranking.rows, settled, options.selection)

  /** The review table's articles with a row by page id and one by title alone, as the page tells
    * them: the engine's line, and that a count must read the file again before a decision, whose
    * save would write both rows back.
    */
  def conflicts: Vector[String] =
    val file = reviewPath.toString
    reviewed.conflicts.map(title => Engine.conflict(file, title) + CountedRun.CountAgain)

  /** The table the review path holds after a decision: every counted article with its decision and
    * suggested name, then the decisions on articles this count lacks.
    */
  def table: Vector[TableRow] =
    val suggested = names.getOrElse(Map.empty).view.mapValues(_.name).toMap
    Review.table(report.ranking.rows, settled, suggested, options.flag)

object CountedRun:

  /** What the page adds to the engine's line of an article the table names twice. */
  private val CountAgain = ", then count again; a decision saved before that writes both back"

/** Where the run is. */
enum Stage:
  /** No count has started. */
  case Idle

  /** A count runs. */
  case Counting(count: Ongoing)

  /** A person stopped the count. */
  case Stopped

  /** The count stopped; `why` tells it as the command line does. */
  case Failed(why: String)

  /** The count has ended. */
  case Counted(run: CountedRun)

/** The run at one moment: where it is, the texts of its last events, oldest first, and why the
  * review table on disk lacks a decision made on the count (`unsaved`, `None` when it holds them
  * all).
  */
final case class Snapshot(stage: Stage, lines: Vector[String], unsaved: Option[String])

/** Why a write wrote nothing. */
enum WriteRefusal:
  /** No count has ended, or one runs: `why` tells which. */
  case NoRun(why: String)

  /** The paths break a rule of the files, each refusal at the setting it is about. */
  case Fields(refusals: Vector[(Field, String)])

  /** The review leaves the list unfit to write, as the command line would refuse it: the lines say
    * why.
    */
  case Held(why: Vector[String])
