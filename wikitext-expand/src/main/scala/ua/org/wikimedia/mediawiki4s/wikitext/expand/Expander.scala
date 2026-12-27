package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.{Siblings, Wikitext}

/** Fills in the templates of a wiki's pages as MediaWiki 1.47 does, without the wiki: the pages
  * come from `source`. No page makes it fail: what cannot be expanded here is left as it is
  * written, and a [[Problem]] tells where and why. Only what `source` throws passes through.
  *
  * It keeps every template that it has read, so use one for all pages of a wiki. Several threads
  * may use it at once.
  */
final class Expander(site: ExpansionSite, source: PageSource, limits: Limits):

  /** One with [[Limits.Default]]. */
  def this(site: ExpansionSite, source: PageSource) = this(site, source, Limits.Default)

  private val titles = Titles(site.syntax.titles)
  private val templates = TemplateCache(site.syntax)

  /** Expands `text`, the wikitext of the page `title`, as it is at the time `at`. */
  def expand(title: PageTitle, text: String, at: Instant): Expansion =
    val page = titles.parsed(title).getOrElse(Title(Namespace.Main, TitleText(title.value)))
    val run = Run(site, page, titles, Templates(source, templates, site, titles), limits, at)
    run.expansion(Wikitext.parse(Siblings.readFrom(text), site.syntax))
