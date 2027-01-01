package ua.org.wikimedia.mediawiki4s.wikitext

/** A change that [[TemplateCall.set]], [[TemplateCall.remove]] or [[Document.edited]] refuses,
  * since the page would not read afterwards as they promise. The message tells the parameter's name
  * and never its value.
  *
  * A mistake of the program, such as an edit of another document, is a plain
  * `IllegalArgumentException`.
  */
final class EditRefusedException private[wikitext] (val reason: EditRefusal, message: String)
    extends IllegalArgumentException(message)

/** Why a change is refused, by what can be done about it. */
enum EditRefusal:

  /** The name or the value does not fit there: another one may. */
  case Value

  /** What the page has in the call or around it stands in the way, such as a `<noinclude>`. A value
    * without markup and `=` may still go in; if that is refused too, a person has to look at the
    * page.
    */
  case Page

  /** Other calls of the same template would go with the old value, which [[Swallowed.Drop]] allows.
    */
  case OtherCalls

  /** The call is of a function or a variable, or has a name that no page can have. */
  case NotATemplate

  /** Two of the edits do not go together: make them one after another, each on the text that the
    * one before it gave.
    */
  case Overlap
