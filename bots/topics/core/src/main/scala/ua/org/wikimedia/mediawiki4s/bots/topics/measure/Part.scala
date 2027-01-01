package ua.org.wikimedia.mediawiki4s.bots.topics.measure

/** `count` of the `whole`, kept as the two counts, so that it can be compared without a rounding.
  */
private[measure] final case class Part(count: Int, whole: Int):

  /** It as a part of 1, 0 when the whole is empty. */
  def share: Double = Shares.of(count, whole)

  /** Whether its share is more than `times` that of `usual`. */
  def isOver(times: Int, usual: Part.Usual): Boolean =
    val (low, high) = (usual.low, usual.high)
    val sum = low.scaled * high.divisor + high.scaled * low.divisor
    scaled * low.divisor * high.divisor * Median.Two > sum * divisor * times

  private def divisor: BigInt = BigInt(whole.max(1))

  private def scaled: BigInt = BigInt(if whole == 0 then 0 else count)

private[measure] object Part:

  /** The median of some shares, as the mean of two: the middle ones, or the middle one twice. */
  final case class Usual(low: Part, high: Part):

    def share: Double = (low.share + high.share) / Median.Two

  /** The median of `parts`, at least one. */
  def usual(parts: Vector[Part]): Usual =
    val sorted = parts.sortBy(_.share)
    Usual(sorted((sorted.size - 1) / Median.Two), sorted(sorted.size / Median.Two))
