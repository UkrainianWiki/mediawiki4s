package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.{SeqMap, VectorMap}

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A `{{…}}` of a page: a call of a template, and also of a parser function or a variable, which
  * only the wiki's words tell from one. Its name and values are the source's text without what
  * MediaWiki removes (comments, `<noinclude>` marks): templates inside are left as written, and
  * nothing is expanded. An extension's tag is kept with all that is in it.
  */
final class TemplateCall private[wikitext] (document: Document, val node: Node.Template):

  private lazy val called = TemplateNames.of(document, node)

  /** The name as written, without blanks around; of a function, its first argument too, which
    * follows the `:`.
    */
  def name: String = TemplateNames.trimmed(document.kept(node.name))

  /** The page that is called. `None` for a function, for a name with a template or a parameter in
    * it or one that no page can have, for a page of another wiki (`{{w:x}}`), and for a subpage
    * name (`{{/x}}`, `{{../x}}`), which is read from the title of the page it stands on.
    */
  def title: Option[PageTitle] = called match
    case CalledName.Page(title) => Some(title)
    case _                      => None

  /** Whether this is a parser function or a variable. A name with `#` first is taken for a
    * function, and so is a function's word before a `:`, with `#` or without it, since the wiki
    * does not tell which of the two it takes: `{{if:x}}` is read so too. A word without `#` that
    * names a namespace of the wiki is that namespace's: `{{Special:A}}` is a page.
    */
  def isFunction: Boolean = called == CalledName.Function

  /** `false` for a name that no page can have, such as `{{a[b}}`: the wiki shows the call as text.
    * A template or a parameter in the name makes this `true`, since only the wiki can tell what it
    * gives, but not one that is inside a link or a tag of the name.
    */
  def isCallable: Boolean = called != CalledName.Impossible

  /** The value of the argument `name`; one without a name has its number, `"1"` for the first. */
  def value(name: String): Option[String] = values.get(name)

  /** The values by name, in the order of the text. Of a name given twice the last value counts, and
    * it stands where the name was first given. An argument without a name is numbered among those
    * without one and keeps the blanks around its value; a named one loses those that PHP's `trim`
    * cuts, so a no-break space stays. Of a function these are the arguments after the first `|`.
    */
  lazy val values: SeqMap[String, String] =
    val (values, _) = node.arguments.foldLeft((VectorMap.empty[String, String], 1)):
      case ((done, number), Argument(None, value)) =>
        (done.updated(number.toString, document.kept(value)), number + 1)
      case ((done, number), Argument(Some(name), value)) =>
        val key = TemplateNames.trimmed(document.kept(name))
        (done.updated(key, TemplateNames.trimmed(document.kept(value))), number)
    values
