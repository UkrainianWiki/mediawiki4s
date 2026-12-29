package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Notices}

/** Adds to a page what a skin does. */
final private[html] class PageViews(site: ExpansionSite):

  private val notices = Notices(site.messages)
  private val box = ContentsBox(site.general.lang, notices)
  private val links = EditLinks(site.general, notices)

  def html(page: Rendered, view: PageView): String =
    val withLinks =
      if view.hasEditLinks then links.written(page.withPlaces)
      else EditLinks.removed(page.withPlaces)
    val whole = view.contents match
      case PageView.Contents.Box     => box.written(withLinks, page.sections)
      case PageView.Contents.Place   => withLinks
      case PageView.Contents.Nothing => ContentsBox.removed(withLinks)
    view.wrapper.filter(_.nonEmpty).fold(whole)(wrapped(whole, _))

  def wrapped(html: String, name: String): String =
    val direction = Direction.of(site.general.lang)
    val attributes = Vector(
      Attribute("class", s"mw-content-$direction $name"),
      Attribute("lang", site.general.lang),
      Attribute("dir", direction)
    )
    s"<div${HtmlAttributes.written(attributes)}>$html</div>"
