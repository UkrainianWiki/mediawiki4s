package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.pageviews.Views

/** When an article's views may not be readers': its mobile share, in whole percents, under `below`
  * or over `above`. A hint for a person, never a reason to leave it out.
  */
final case class MobileFlag(below: Int, above: Int):

  /** Compared in whole numbers (the mobile views a hundred times against the total times the
    * cut-off), so a share exactly at a cut-off is not marked; an article without views has a share
    * of 0.
    */
  def flags(views: Views): Boolean =
    val total = views.total
    val mobile = views.mobile * MobileFlag.Percent
    if total == 0 then below > 0
    else mobile < below * total || mobile > above * total

object MobileFlag:
  private val Percent = 100

  /** The cut-offs of the lists up to now: under 5% or over 95% mobile. */
  val Default: MobileFlag = MobileFlag(5, 95)

  /** The cut-offs a person may give. */
  val Range: Range = 0 to Percent
