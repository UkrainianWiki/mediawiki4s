package ua.org.wikimedia.mediawiki4s.bots

/** The masked display of a text: the spans hidden, a little context kept. */
object Masking:

  val Block: Char = '█'

  /** Replaces each character of each span `[from, until)` with `Block`, keeps the text within
    * `context` characters of a span and drops the rest with `…` at each cut. Overlapping spans
    * merge.
    */
  def mask(text: String, spans: Seq[(Int, Int)], context: Int = 24): String =
    val spansMerged = merge(
      spans.map((from, until) => (math.max(from, 0), math.min(until, text.length))).filter(_ < _)
    )
    if spansMerged.isEmpty then text
    else
      val hidden = new Array[Boolean](text.length)
      for (from, until) <- spansMerged; i <- from until until do hidden(i) = true
      val kept = merge(
        spansMerged.map((from, until) =>
          (math.max(from - context, 0), math.min(until + context, text.length))
        )
      )
      val out = new StringBuilder
      var position = 0
      for (from, until) <- kept do
        if from > position || (from > 0 && position == 0) then out.append('…')
        for i <- from until until do out.append(if hidden(i) then Block else text(i))
        position = until
      if position < text.length then out.append('…')
      out.toString

  private def merge(ranges: Seq[(Int, Int)]): Vector[(Int, Int)] =
    ranges.sorted.foldLeft(Vector.empty[(Int, Int)]) {
      case (acc :+ ((from, until)), (nextFrom, nextUntil)) if nextFrom <= until =>
        acc :+ ((from, math.max(until, nextUntil)))
      case (acc, range) => acc :+ range
    }
