package ua.org.wikimedia.mediawiki4s.wikitext

/** What [[TemplateCall.set]] and [[TemplateCall.remove]] do when the text that they would take away
  * holds other calls of the same template. In a list of rows that is nearly always a fault of the
  * page: a `<ref>` that is not closed makes the rows after it a part of the value. For
  * [[TableCell.set]] and [[TableRow.remove]] they are the calls that begin a line there, each of
  * which may stand for rows or cells, and the cells that such a `<ref>` has made a part of a text.
  */
enum Swallowed:

  /** The change is refused. */
  case Refuse

  /** The calls, or the cells, are taken away with the text. */
  case Drop
