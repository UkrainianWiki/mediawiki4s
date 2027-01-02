package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.{LinkRules, Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}

/** Writes the links of a page to other pages (`LinkRenderer`). */
final private[html] class LinkHtml(
    site: ExpansionSite,
    rules: LinkRules,
    titles: Titles,
    notices: Notices
):

  /** The link with `words`, HTML, that leads to `target` of this wiki. A special page has the
    * wiki's name for it, whichever it is called by (`LinkRenderer::normalizeTarget`). One that is
    * there has the classes `more`, which extensions give it (`onGetLinkColours`).
    */
  def toPage(
      target: Title,
      words: String,
      look: Look,
      more: Vector[String] = Vector.empty
  ): String =
    val title = site.specialPage(target).getOrElse(target)
    val name = titles.format(title)
    val inside = shown(words, name)
    look match
      case Look.Missing =>
        val href = Urls.local(name, "action=edit&redlink=1", site.general)
        written(href, "new", notices.text(LinkHtml.NotThere, name), inside)
      case Look.Redirect | Look.Plain =>
        val kinds = Option.when(look == Look.Redirect)("mw-redirect") ++ more
        written(addressOf(title, name), kinds.mkString(" "), name, inside)

  /** Where a link to `leadsTo` leads, a page of another wiki too, and the name that it shows for
    * it.
    */
  def target(leadsTo: Title): (String, String) =
    val title = site.specialPage(leadsTo).getOrElse(leadsTo)
    title.interwiki match
      case Some(prefix) => (addressIn(prefix, title), s"$prefix:${title.text.value}")
      case None         =>
        val name = titles.format(title)
        (addressOf(title, name), name)

  /** Where `title` lies, a special page under the name that it is called by. */
  def addressOf(title: Title): String =
    title.interwiki.fold(addressOf(title, titles.format(title)))(addressIn(_, title))

  private def addressOf(title: Title, name: String): String =
    val section = title.fragment.filter(_.nonEmpty).fold("")(part => s"#${Anchors.id(part)}")
    // A link to a part of the page itself has nothing else in its address.
    if name.isEmpty && section.nonEmpty then section
    else Urls.local(name, "", site.general) + section

  /** The same to `title` of the wiki that `prefix` leads to. */
  def toWiki(prefix: String, title: Title, inside: String): String =
    written(addressIn(prefix, title), "extiw", s"$prefix:${title.text.value}", inside)

  private def addressIn(prefix: String, title: Title): String =
    val wiki = rules.otherWikis.get(prefix)
    val section = title.fragment.fold(""): part =>
      if wiki.exists(_.isLocal) then s"#${Anchors.id(part)}"
      else s"#${Anchors.legacyAttribute(part)}"
    val page = wiki.fold("")(_.url).replace("$1", Urls.ofPage(title.text.value))
    // MediaWiki leaves out a query with nothing in it.
    page.stripSuffix("?") + section

  /** What a link to the page itself becomes. */
  def toItself(title: Title, words: String): String =
    val inside = shown(words, titles.format(title))
    val attributes = title.fragment.filter(_.nonEmpty) match
      case None       => Vector(Attribute("class", "mw-selflink selflink"))
      case Some(part) =>
        Vector(
          Attribute("class", "mw-selflink-fragment"),
          Attribute("href", s"#${Anchors.id(part)}")
        )
    s"<a${HtmlAttributes.written(attributes)}>$inside</a>"

  /** A page is called by its name when nothing is left of the words, as of `''''`. */
  private def shown(words: String, name: String): String =
    if words.isEmpty then Escaping.htmlWithApostrophe(name) else words

  private def written(href: String, kind: String, title: String, inside: String): String =
    val named = Option.when(title.nonEmpty)(Attribute("title", title))
    val attributes = Vector(Attribute("href", href), Attribute("class", kind)) ++ named
    s"<a${HtmlAttributes.written(attributes)}>$inside</a>"

private[html] object LinkHtml:

  /** The message that names a page that is not there. */
  val NotThere: String = "red-link-title"

  /** The class of a link to a page of disambiguation. */
  val Disambiguation: String = "mw-disambig"

  def isSpecial(title: Title): Boolean = title.ns == Namespace.Special
