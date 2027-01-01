package ua.org.wikimedia.mediawiki4s.wikitext

/** A tag of HTML as the page writes it, `<span class="a">`, `</span>` or `<br>`, one of those that
  * MediaWiki allows. [[Document.tags]] gives them.
  *
  * Nothing is mended: a tag is given also where MediaWiki leaves it out or moves it, and an
  * attribute also where MediaWiki does not pass it on, as `onclick`. The `name` is in small
  * letters. A tag in a call is given too where the call stands in another tag, so the spans of the
  * two overlap. A tag that `isEnd` has no attributes and no `end`.
  *
  * The `end` of a tag is the next one of its name that belongs to no later tag, also where the two
  * cross others: `<b>a<i>b</b>c</i>`. It is looked for in the same text, so not across the braces
  * of a call, and not across the border of a cell of a table. Without one it is `None`: for `<br>`,
  * `<hr>`, `<wbr>` and `<li/>`, which have none, and for a `<li>`, `<p>`, `<td>` or the like that
  * leaves it out, or whose end stands behind that of what is around it: `<b><p>a</b></p>`. What
  * stands between the two is `Span(tag.span.end, end.span.start)`.
  */
final class HtmlTag private[wikitext] (
    val span: Span,
    val name: String,
    val isEnd: Boolean,
    val end: Option[HtmlTag],
    read: => Map[String, String]
):

  /** The attributes by their names in small letters, in the order of the tag, each value with its
    * codes decoded, without blanks at its ends and with one for each run of them; the last of a
    * name counts, and one without a value has an empty one. What `<nowiki>` holds counts as if it
    * stood in the tag itself. A call in a value is there as it is written, but for `{{!}}`, which
    * is the `|` that it gives. One that stands among the attributes may give some, and only the
    * wiki knows them.
    */
  lazy val attributes: Map[String, String] = read
