package ua.org.wikimedia.mediawiki4s.wikitext

/** Something broken in a page, of the sort `kind`. `span` is the piece to show, and `related` are
  * the others that belong to it, in the order of the text; [[FaultKind]] tells which. No text of
  * the page is in it but the name of a tag or of a parameter.
  */
final case class Fault(kind: FaultKind, span: Span, related: Vector[Span])

/** What may be broken in a page. More cases may come in any release, so a `match` needs a last
  * `case _`.
  */
enum FaultKind:

  /** `{{` or `{{{` that begins no call and no parameter, since it does not end: all the braces that
    * stand together there. A `[[` that is open keeps it open too, as in `{{a|[[b}}`.
    */
  case UnclosedCall

  /** `[[` without its `]]`. */
  case UnclosedLink

  /** An end without a beginning: `}}` or `]]`. */
  case StrayEnd
