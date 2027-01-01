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

  /** An end without a beginning: `}}`, `]]`, `</ref>` and its like, or `-->`. */
  case StrayEnd

  /** A tag of an extension, such as `<ref>`, without its closing one or without its own `>`. It may
    * have taken the end of the next one of its name, and all that stands between them: then it is
    * told at the first of the two.
    *
    * @param name
    *   the tag's, in lower case
    */
  case UnclosedTag(name: String)

  /** `<!--` without its `-->`, which hides all that follows. */
  case UnclosedComment
