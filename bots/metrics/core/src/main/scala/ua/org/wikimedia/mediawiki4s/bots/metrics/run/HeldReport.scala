package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import ua.org.wikimedia.mediawiki4s.bots.metrics.report.ReportData

/** The report of a run that lacks activities which a person skipped, for a year whose folder has a
  * report already. Nothing of it is written, so that one stays as it is until a person says
  * otherwise: `data` is what `report.json` would hold, and [[save]] writes the files. It is in
  * memory alone, and lost with the program.
  */
final class HeldReport private[metrics] (
    val data: ReportData,
    write: (RunEvent => Unit) => Outcome
):

  /** Writes the report over the year's, as the run would have, telling its events through `tell`.
    * What a person has written in the differences since the run read them is kept.
    */
  def save(tell: RunEvent => Unit): Outcome = write(tell)
