package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.ActivityCount
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Report, ReportData}

/** What a run that goes on has counted for its year at one moment, told through the run's
  * [[RunControl]]. It changes no more, so its report can be made on any thread, whenever it is
  * needed; `done` is how many activities are counted or could not be, more at each later moment.
  * Its own text names no account.
  *
  * @param make
  *   the report, given the ids of the activities that a person has skipped
  * @param counts
  *   what is counted
  */
final class CountSoFar private[metrics] (
    val done: Int,
    make: Set[String] => ReportData,
    counts: Vector[ActivityCount]
):

  /** The report of what is counted, made as the finished one is. Of the others
    * [[ReportData.notCounted]] has those in `skipped` as skipped, and the rest that did not fail as
    * waiting. It has nothing yet of who edited later, which a run looks for last. It takes a
    * noticeable time of a large year.
    */
  def data(skipped: Set[String]): ReportData = make(skipped)

  /** Whom the activity counted, as the report's table of people has them; `None` for one that is
    * not counted yet. It names accounts.
    */
  private[metrics] def people(activity: String): Option[Vector[Report.Person]] =
    counts.find(_.activity.id == activity).map(Report.peopleOf)

  override def toString: String = s"CountSoFar(${done.toString})"
