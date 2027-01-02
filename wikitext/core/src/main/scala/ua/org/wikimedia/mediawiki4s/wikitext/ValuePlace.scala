package ua.org.wikimedia.mediawiki4s.wikitext

/** Where the text of a value or of a cell stands in `page`, without the comments and the marks such
  * as `<noinclude>` at its ends. It is `None` where nothing else is there.
  */
private[wikitext] final class ValuePlace(page: Document):

  /** The place with the blanks at its ends. */
  def withBlanks(value: Part): Option[Span] = placeOf(value, Some(_))

  /** The place without them. */
  def withoutBlanks(value: Part): Option[Span] = placeOf(value, inBlanks)

  /** From the first to the last of what counts in `value`, its texts as `ofText` leaves them. */
  private def placeOf(value: Part, ofText: Span => Option[Span]): Option[Span] =
    val counted = value.nodes.flatMap:
      case Node.Text(span)                  => ofText(span)
      case _: (Node.Comment | Node.Ignored) => None
      case node                             => Some(node.span)
    for
      first <- counted.headOption
      last <- counted.lastOption
    yield Span(first.start, last.end)

  private def inBlanks(span: Span): Option[Span] =
    val text = page.text(span)
    val start = span.start + Blanks.leading(text).length
    Option.when(start < span.end)(Span(start, span.end - Blanks.trailing(text).length))
