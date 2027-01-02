package ua.org.wikimedia.mediawiki4s.wikitext

/** A change that [[TemplateCall.set]], [[TemplateCall.remove]], [[TableCell.set]],
  * [[TableRow.remove]], [[Table.addRow]] or [[Document.edited]] refuses, since the page would not
  * read afterwards as they promise. The message tells the parameter's name, or the table, the row
  * and the column, and never a text.
  *
  * A mistake of the program, such as an edit of another document, is a plain
  * `IllegalArgumentException`.
  */
final class EditRefusedException private[wikitext] (val reason: EditRefusal, message: String)
    extends IllegalArgumentException(message)

/** Why a change is refused, by what can be done about it. */
enum EditRefusal:

  /** The name, the value or the text of a cell does not fit there, or a row has too many or too
    * few: others may.
    */
  case Value

  /** What the page has in the call, the cell or the row or around it stands in the way, such as a
    * `<noinclude>`. A value without markup and `=` may still go in; if that is refused too, a
    * person has to look at the page.
    */
  case Page

  /** Calls would go with the old text, which [[Swallowed.Drop]] allows: others of the same template
    * with a value, and with the text of a cell or a row those that begin a line, which may stand
    * for rows. Or other cells would go, which a tag without its end has made a part of the text.
    */
  case OtherCalls

  /** The call is of a function or a variable, or has a name that no page can have. */
  case NotATemplate

  /** Two of the edits do not go together: make them one after another, each on the text that the
    * one before it gave.
    */
  case Overlap
