package ua.org.wikimedia.mediawiki4s.wikitext

/** Something broken in a page, of the sort `kind`; only [[Document.faults]] makes one. `span` is
  * the piece to show, and `related` are the others that belong to it, in the order of the text;
  * [[FaultKind]] tells which. No text of the page is in it but the name of a tag or of a parameter.
  * Two with the same of all this are equal.
  */
final class Fault private[wikitext] (
    val kind: FaultKind,
    val span: Span,
    val related: Vector[Span]
):

  override def equals(other: Any): Boolean = other match
    case that: Fault => kind == that.kind && span == that.span && related == that.related
    case _           => false

  override def hashCode: Int = (kind, span, related).hashCode

  override def toString: String = s"Fault($kind, $span, $related)"

/** What stands in pairs in wikitext, of which one may be missing. More cases may come in any
  * release, so a `match` needs a last `case _`.
  */
enum PairedMark:

  /** `{{` and `}}`. */
  case Call

  /** `[[` and `]]`. */
  case Link

  /** `<!--` and `-->`. */
  case Comment

  /** The tags of an extension, such as `<ref>` and `</ref>`.
    *
    * @param name
    *   the tag's, in lower case
    */
  case Tag(name: String)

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

  /** An end without a beginning, or with a half of one, as in `[a]]`. A `-->` with a text before
    * and behind it in its line is an arrow, and none.
    *
    * @param of
    *   what it would end: `}}`, `]]`, `-->`, or `</ref>` and its like
    */
  case StrayEnd(of: PairedMark)

  /** A tag of an extension, such as `<ref>`, without its closing one or without its own `>`. It may
    * have taken the end of the next one of its name, and all that stands between them: then it is
    * told at the first of the two. `<nowiki>` and `<pre>` may show such a tag, so of these it is
    * told only when there are [[SwallowedCalls]] too.
    *
    * @param name
    *   the tag's, in lower case
    */
  case UnclosedTag(name: String)

  /** `<!--` without its `-->`, which hides all that follows. */
  case UnclosedComment

  /** A tag in a value of a call, at any depth of it, that is [[UnclosedTag]] and so took other
    * calls of the same template into that value, as a `<ref name="x">` without its slash takes the
    * rows after it. `related` has the `{{` of each, whether the call is whole there or only begins.
    */
  case SwallowedCalls

  /** A parameter that a template, also one of another wiki, is given more than once. The last one
    * counts, and `related` are the earlier ones, each with its name.
    *
    * @param name
    *   the parameter's, a number for one without a name
    * @param isSame
    *   whether the template would get the same value from each, so that nothing is lost
    */
  case DoubledParameter(name: String, isSame: Boolean)
