package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.wikitext.Span

/** The `-{…}-` of a page, which have a text for each way of writing a language. */
private[expand] object Conversions:

  /** `-{`, but not the `-` before a call: of three braces MediaWiki takes the first for this. */
  private val Opened = "-\\{(?!\\{(?!\\{))".r
  private val Closed = "}-"

  /** Where those of `text`, a page with its calls expanded, come from: a call of the page, or the
    * stretch of its own text between two; the page is `length` long.
    */
  def places(text: String, pieces: Vector[Piece], length: Int): Vector[Span] =
    val end = text.lastIndexOf(Closed)
    val starts = Opened.findAllMatchIn(text).map(_.start).takeWhile(_ < end).toVector
    if starts.isEmpty then Vector.empty
    else
      val stretches = stretchesOf(pieces, text.length, length)
      // Both are in order, so that one pass finds the stretch of each.
      val left = stretches.iterator.buffered
      starts
        .flatMap: start =>
          while left.headOption.exists((result, _) => result.end <= start) do left.next(): Unit
          left.headOption.map((_, source) => source)
        .distinct

  /** What each call and each stretch between two gave, with its own place, in order. */
  private def stretchesOf(pieces: Vector[Piece], whole: Int, length: Int): Vector[(Span, Span)] =
    val calls = pieces.map(piece => piece.result -> piece.call)
    val (results, sources) = calls.unzip
    val between = gaps(results, whole).zip(gaps(sources, length))
    between.zipAll(calls, NoStretch, NoStretch).flatMap((gap, call) => Vector(gap, call))

  private def gaps(spans: Vector[Span], length: Int): Vector[Span] =
    (0 +: spans.map(_.end)).zip(spans.map(_.start) :+ length).map(Span(_, _))

  private val NoStretch = Span(0, 0) -> Span(0, 0)
