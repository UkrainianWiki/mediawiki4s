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

  /** `[[` without its `]]`, or with single ones only, as in `[[a]b]`. */
  case UnclosedLink

  /** An end without a beginning, or with a half of one, as in `[a]]`: `}}`, `]]`, `</ref>` and its
    * like, or `-->`. A `-->` with a text before and behind it in its line is an arrow, and none.
    */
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

  /** A tag in a value of a call that is [[UnclosedTag]] and so took other calls of the same
    * template into that value, as a `<ref name="x">` without its slash takes the rows after it.
    * `related` has the `{{` of each, whether the call is whole there or only begins.
    */
  case SwallowedCalls

  /** A parameter that a template is given more than once. The last one counts, and `related` are
    * the earlier ones, each with its name.
    *
    * @param name
    *   the parameter's, a number for one without a name
    * @param isSame
    *   whether the template would get the same value from each, so that nothing is lost
    */
  case DoubledParameter(name: String, isSame: Boolean)
