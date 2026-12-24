package ua.org.wikimedia.mediawiki4s.bots.topics.measure

private[measure] object Shares:

  /** `part` of `whole`, 0 when the whole is empty. */
  def of(part: Int, whole: Int): Double = if whole == 0 then 0.0 else part.toDouble / whole
