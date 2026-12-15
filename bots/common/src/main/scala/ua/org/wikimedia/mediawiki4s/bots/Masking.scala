package ua.org.wikimedia.mediawiki4s.bots

/** The characters `[from, until)` of a text. */
final case class Span(from: Int, until: Int)

object Span:
  given Ordering[Span] = Ordering.by(s => (s.from, s.until))

  /** `spans` sorted, the overlapping and touching ones merged into one. */
  def merge(spans: Seq[Span]): Vector[Span] =
    spans.sorted.foldLeft(Vector.empty[Span]) {
      case (acc :+ last, next) if next.from <= last.until =>
        acc :+ last.copy(until = math.max(last.until, next.until))
      case (acc, next) => acc :+ next
    }

/** The masked display of a text: the spans hidden, a little context kept. */
object Masking:

  val Block: Char = '█'

  /** The characters of text kept on each side of a masked span by default. */
  val DefaultContext: Int = 24

  /** [[mask]] with [[DefaultContext]]. */
  def mask(text: String, spans: Seq[Span]): String = mask(text, spans, DefaultContext)

  /** Replaces each character of each span with `Block`, keeps the text within `context` characters
    * of a span and drops the rest with `…` at each cut. Overlapping spans merge.
    */
  def mask(text: String, spans: Seq[Span], context: Int): String =
    val masked = Span.merge(
      spans
        .map(s => Span(math.max(s.from, 0), math.min(s.until, text.length)))
        .filter(s => s.from < s.until)
    )
    if masked.isEmpty then text
    else
      val hidden = new Array[Boolean](text.length)
      for span <- masked; i <- span.from until span.until do hidden(i) = true
      val kept = Span.merge(
        masked.map(s =>
          Span(math.max(s.from - context, 0), math.min(s.until + context, text.length))
        )
      )
      val out = new StringBuilder
      var position = 0
      for span <- kept do
        if span.from > position || (span.from > 0 && position == 0) then out.append('…')
        for i <- span.from until span.until do out.append(if hidden(i) then Block else text(i))
        position = span.until
      if position < text.length then out.append('…')
      out.toString
